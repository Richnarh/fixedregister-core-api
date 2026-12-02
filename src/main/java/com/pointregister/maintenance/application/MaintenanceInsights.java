package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.OperatingHours;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/**
 * What maintenance adds up to: operating hours and uptime, the asset's Maintenance tab, and the dashboards.
 * <ul>
 *   <li>Operating hours are set per category (a category without them takes its nearest parent's, else 24/7); uptime
 *       counts downtime only inside them ({@link UptimeRules}).</li>
 *   <li>The asset's Maintenance tab: its plans and next due points, open work, history, downtime, lifetime and
 *       12-month cost, uptime over 30 days and 12 months, and the repair-or-replace flag.</li>
 *   <li>The dashboard (a branch and those below it, or everything in reach), for the active sector when given:
 *       overdue preventive work, work due this week, open work by status, faults waiting, assets out of service,
 *       downtime and cost this month, the five costliest assets, repair-or-replace flags; the organisation view adds the
 *       branches (each rolled up through the tree), vendors' service levels and the cost trend by month.</li>
 * </ul>
 * Costs are labour plus every cost line (parts net of returns, vendor, other) of work not cancelled or rejected. The
 * repair-or-replace flag: 12-month cost above the setting's % of the asset's cost (its book value until Phase 7).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MaintenanceInsights {
    static final ZoneId ZONE = MaintenanceNotifications.ZONE;
    private static final String OPEN = "('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')";
    /** The cost of each work order: labour and cost lines. */
    private static final String COST = """
            (SELECT COALESCE(sum(l.amount), 0) FROM work_order_labour l WHERE l.work_order_id = w.id AND l.deleted_at IS NULL)
            + (SELECT COALESCE(sum(c.amount), 0) FROM work_order_cost c WHERE c.work_order_id = w.id AND c.deleted_at IS NULL)""";

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final MaintenanceSettingsService settings;

    public MaintenanceInsights(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger,
                               MaintenanceSettingsService settings) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.settings = settings;
    }

    // ---- operating hours

    public record HoursView(UUID categoryId, String categoryName, JsonNode weeklySchedule, long version) {
    }

    /** {@code GET /maintenance/operating-hours}: the categories that have their own. */
    public List<HoursView> hours() {
        List<OperatingHours> list = OperatingHours.query(cs.getEm()).whereIsNull(OperatingHours._deletedAt).list();
        Map<UUID, String> names = new HashMap<>();
        if (!list.isEmpty()) {
            cs.sql("SELECT id, name FROM asset_category WHERE id IN (:ids)").param("ids", list.stream().map(OperatingHours::getCategoryId).toList())
                    .list(r -> names.put((UUID) r.get(0), r.getString(1)));
        }
        return list.stream().map(h -> new HoursView(h.getCategoryId(), names.get(h.getCategoryId()),
                MaintenanceSettingsService.JSON.readTree(h.getWeeklySchedule()), h.getVersion())).toList();
    }

    /**
     * {@code PUT /maintenance/operating-hours/{categoryId}}: the category's weekly schedule ({@code {}} is 24/7; null
     * removes its own, so it takes its parent's). 400 {@code SCHEDULE_INVALID}; 404 {@code CATEGORY_NOT_FOUND}.
     */
    @Transactional
    public HoursView setHours(UUID categoryId, JsonNode schedule) {
        Long found = cs.sql("SELECT count(*) FROM asset_category WHERE id = :id AND organisation_id = :org AND deleted_at IS NULL")
                .param("id", categoryId).param("org", CurrentUser.organisationId()).scalar(Long.class);
        if (found == null || found == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
        // one row per category (V49's unique key counts removed rows too): removing marks it, setting revives it; an
        // upsert, so two first settings at once never clash
        if (schedule == null || schedule.isNull()) {
            cs.sql("UPDATE operating_hours SET deleted_at = now(), updated_at = now(), updated_by = :by, version = version + 1"
                            + " WHERE organisation_id = :org AND category_id = :cat AND deleted_at IS NULL")
                    .param("by", com.pointregister.config.Auditor.current()).param("org", CurrentUser.organisationId()).param("cat", categoryId)
                    .update();
            return new HoursView(categoryId, null, null, 0);
        }
        UptimeRules.parse(schedule);
        Long version = cs.sql("""
                        INSERT INTO operating_hours (id, organisation_id, category_id, weekly_schedule, created_at, created_by)
                        VALUES (:id, :org, :cat, CAST(:schedule AS jsonb), now(), :by)
                        ON CONFLICT (organisation_id, category_id) DO UPDATE SET weekly_schedule = EXCLUDED.weekly_schedule,
                            deleted_at = NULL, updated_at = now(), updated_by = EXCLUDED.created_by, version = operating_hours.version + 1
                        RETURNING version""")
                .param("id", JavaUtils.genId()).param("org", CurrentUser.organisationId()).param("cat", categoryId)
                .param("schedule", MaintenanceSettingsService.JSON.writeValueAsString(schedule))
                .param("by", com.pointregister.config.Auditor.current())
                .scalar(Long.class);
        return new HoursView(categoryId, null, schedule, version == null ? 0 : version);
    }

    /** The asset's schedule: its category's operating hours, else the nearest parent's, else 24/7. */
    public UptimeRules.Schedule scheduleOf(UUID categoryId) {
        String json = cs.sql("""
                        SELECT h.weekly_schedule::text FROM asset_category me JOIN asset_category c ON me.path <@ c.path
                        JOIN operating_hours h ON h.category_id = c.id AND h.deleted_at IS NULL
                        WHERE me.id = :cat ORDER BY nlevel(c.path) DESC LIMIT 1""")
                .param("cat", categoryId).list(r -> r.getString(0)).stream().findFirst().orElse(null);
        return json == null ? UptimeRules.Schedule.ALWAYS : UptimeRules.parse(MaintenanceSettingsService.JSON.readTree(json));
    }

    /** An asset's uptime over [from, to). */
    UptimeRules.Uptime uptime(UUID assetId, UUID categoryId, OffsetDateTime from, OffsetDateTime to) {
        List<UptimeRules.Down> downs = cs.sql("""
                        SELECT started_at, ended_at FROM downtime WHERE asset_id = :asset AND deleted_at IS NULL
                        AND started_at < :to AND (ended_at IS NULL OR ended_at > :from)""")
                .param("asset", assetId).param("from", from).param("to", to)
                .list(r -> new UptimeRules.Down(offset(r.get(0)), offset(r.get(1))));
        return UptimeRules.uptime(scheduleOf(categoryId), downs, from, to, ZONE);
    }

    // ---- the asset's Maintenance tab

    public record PlanDue(UUID planId, String name, String type, LocalDate lastDoneAt, BigDecimal lastDoneMeter, LocalDate nextDueDate,
                          BigDecimal nextDueMeter, LocalDate projectedDueDate) {
    }

    public record WorkLine(UUID id, String number, String type, String priority, String status, String title, OffsetDateTime createdAt,
                           OffsetDateTime completedAt, OffsetDateTime completionDueAt, BigDecimal cost) {
    }

    public record DowntimeLine(UUID id, String cause, String reason, OffsetDateTime startedAt, OffsetDateTime endedAt, BigDecimal hours,
                               UUID workOrderId) {
    }

    public record AssetMaintenance(UUID assetId, List<PlanDue> plans, List<WorkLine> open, List<WorkLine> history,
                                   List<DowntimeLine> downtime, BigDecimal costLifetime, BigDecimal cost12Months, String currency,
                                   UptimeRules.Uptime uptime30Days, UptimeRules.Uptime uptime12Months, boolean repairOrReplace,
                                   BigDecimal repairReplaceThreshold) {
    }

    /** {@code GET /assets/{id}/maintenance}. 404 {@code ASSET_NOT_FOUND}. */
    public AssetMaintenance asset(UUID assetId) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        List<PlanDue> plans = cs.sql("""
                        SELECT p.id, p.name, p.plan_type, s.last_done_at, s.last_done_meter, s.next_due_date, s.next_due_meter, s.projected_due_date
                        FROM plan_asset_state s JOIN maintenance_plan p ON p.id = s.plan_id
                        WHERE s.asset_id = :asset AND s.deleted_at IS NULL AND p.deleted_at IS NULL AND p.active
                        ORDER BY s.next_due_date NULLS LAST, p.name""")
                .param("asset", assetId)
                .list(r -> new PlanDue((UUID) r.get(0), r.getString(1), r.getString(2), localDate(r.get(3)), (BigDecimal) r.get(4),
                        localDate(r.get(5)), (BigDecimal) r.get(6), localDate(r.get(7))));
        List<WorkLine> open = work("w.asset_id = :asset AND w.status IN " + OPEN, Map.of("asset", assetId), "w.created_at DESC", 100);
        List<WorkLine> history = work("w.asset_id = :asset AND w.status NOT IN " + OPEN, Map.of("asset", assetId), "w.created_at DESC", 100);
        List<DowntimeLine> downtime = cs.sql("""
                        SELECT id, cause, reason, started_at, ended_at, hours, work_order_id FROM downtime
                        WHERE asset_id = :asset AND deleted_at IS NULL ORDER BY started_at DESC LIMIT 100""")
                .param("asset", assetId)
                .list(r -> new DowntimeLine((UUID) r.get(0), r.getString(1), r.getString(2), offset(r.get(3)), offset(r.get(4)),
                        (BigDecimal) r.get(5), (UUID) r.get(6)));
        OffsetDateTime now = AppTime.now();
        BigDecimal lifetime = cost("w.asset_id = :asset", Map.of("asset", assetId));
        Map<String, Object> p12 = new HashMap<>(Map.of("asset", assetId, "since", now.minusMonths(12)));
        BigDecimal last12 = cost("w.asset_id = :asset AND w.created_at >= :since", p12);
        BigDecimal percent = settings.current(CurrentUser.organisationId()).getRepairReplacePercent();
        BigDecimal threshold = threshold(a.acquisitionCost(), percent);
        return new AssetMaintenance(assetId, plans, open, history, downtime, lifetime, last12, a.currency(),
                uptime(assetId, a.categoryId(), now.minusDays(30), now), uptime(assetId, a.categoryId(), now.minusMonths(12), now),
                repairOrReplace(last12, threshold), threshold);
    }

    /** The cost above which an asset is flagged: the setting's % of its cost (null when it has none). */
    static BigDecimal threshold(BigDecimal assetCost, BigDecimal percent) {
        if (assetCost == null || assetCost.signum() <= 0 || percent == null) return null;
        return assetCost.multiply(percent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    static boolean repairOrReplace(BigDecimal cost12Months, BigDecimal threshold) {
        return threshold != null && cost12Months != null && cost12Months.compareTo(threshold) > 0;
    }

    // ---- the dashboards

    public record StatusCount(String status, long count) {
    }

    public record CostlyAsset(UUID assetId, String code, String name, BigDecimal cost12Months, BigDecimal threshold, boolean repairOrReplace) {
    }

    public record BranchLine(UUID branchId, String branchName, UUID parentId, long open, long overdue, long faultsWaiting, long outOfService,
                             BigDecimal costThisMonth, BigDecimal downtimeHoursThisMonth) {
    }

    public record VendorLine(UUID vendorId, String vendorName, long workOrders, long responseMet, long responseMissed, long resolutionMet,
                             long resolutionMissed, BigDecimal cost) {
    }

    public record MonthCost(String month, BigDecimal cost) {
    }

    public record Summary(String level, UUID branchId, String sector, long overduePreventive, long dueThisWeek, List<StatusCount> openByStatus,
                          long faultsWaiting, long outOfService, BigDecimal downtimeHoursThisMonth, BigDecimal costThisMonth,
                          List<CostlyAsset> topCostly, List<CostlyAsset> repairOrReplace, List<BranchLine> branches,
                          List<VendorLine> vendors, List<MonthCost> costTrend) {
    }

    /**
     * {@code GET /maintenance/summary?level=organisation|branch&branchId=&sector=}: a branch's dashboard (it and those
     * below) or everything in reach; the organisation level adds branches, vendors and the cost trend. 404
     * {@code BRANCH_NOT_FOUND}, {@code SECTOR_NOT_FOUND}.
     */
    public Summary summary(String level, UUID branchId, String sectorIn) {
        boolean organisation = !"branch".equalsIgnoreCase(level);
        Scope s = scope(branchId, sectorIn);
        LocalDate today = AppTime.now().atZoneSameInstant(ZONE).toLocalDate();
        OffsetDateTime monthStart = today.withDayOfMonth(1).atStartOfDay(ZONE).toOffsetDateTime();
        Map<String, Object> p = new HashMap<>(s.params());
        p.put("today", today);
        p.put("week", today.plusDays(7));
        p.put("month", monthStart);
        p.put("now", AppTime.now());
        long overdue = count("SELECT count(*) FROM work_order w JOIN asset a ON a.id = w.asset_id WHERE w.deleted_at IS NULL AND " + s.where()
                + " AND w.type = 'PREVENTIVE' AND w.status IN " + OPEN + " AND w.due_date < :today", p);
        long dueWeek = count("SELECT count(*) FROM plan_asset_state ps JOIN asset a ON a.id = ps.asset_id JOIN maintenance_plan pl ON pl.id = ps.plan_id"
                + " WHERE ps.deleted_at IS NULL AND pl.active AND pl.deleted_at IS NULL AND " + s.whereAsset()
                + " AND COALESCE(ps.projected_due_date, ps.next_due_date) BETWEEN :today AND :week", p);
        List<StatusCount> byStatus = cs.sql("SELECT w.status, count(*) FROM work_order w JOIN asset a ON a.id = w.asset_id WHERE w.deleted_at IS NULL AND "
                        + s.where() + " AND w.status IN " + OPEN + " GROUP BY w.status ORDER BY w.status").params(p)
                .list(r -> new StatusCount(r.getString(0), r.getLong(1)));
        long faults = count("SELECT count(*) FROM fault_request f JOIN asset a ON a.id = f.asset_id WHERE f.deleted_at IS NULL AND f.status = 'NEW' AND "
                + s.whereAsset().replace("a.branch_id", "f.branch_id"), p);
        long out = count("SELECT count(*) FROM downtime d JOIN asset a ON a.id = d.asset_id WHERE d.deleted_at IS NULL AND d.ended_at IS NULL AND "
                + s.whereAsset(), p);
        BigDecimal downHours = cs.sql("""
                        SELECT COALESCE(sum(EXTRACT(EPOCH FROM (COALESCE(d.ended_at, :now) - GREATEST(d.started_at, :month))) / 3600), 0)
                        FROM downtime d JOIN asset a ON a.id = d.asset_id
                        WHERE d.deleted_at IS NULL AND (d.ended_at IS NULL OR d.ended_at > :month) AND\s""" + s.whereAsset()).params(p)
                .scalar(BigDecimal.class);
        BigDecimal costMonth = costSql("w.created_at >= :month AND " + s.where(), p);
        BigDecimal percent = settings.current(CurrentUser.organisationId()).getRepairReplacePercent();
        Map<String, Object> pc = new HashMap<>(p);
        pc.put("since", AppTime.now().minusMonths(12));
        List<CostlyAsset> costly = cs.sql("SELECT a.id, a.code, a.name, a.acquisition_cost, sum(" + COST + ") AS cost FROM work_order w"
                        + " JOIN asset a ON a.id = w.asset_id WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED')"
                        + " AND w.created_at >= :since AND " + s.where() + " GROUP BY a.id, a.code, a.name, a.acquisition_cost"
                        + " HAVING sum(" + COST + ") > 0 ORDER BY cost DESC").params(pc)
                .list(r -> {
                    BigDecimal t = threshold((BigDecimal) r.get(3), percent);
                    BigDecimal c = (BigDecimal) r.get(4);
                    return new CostlyAsset((UUID) r.get(0), r.getString(1), r.getString(2), c, t, repairOrReplace(c, t));
                });
        List<BranchLine> branchLines = organisation ? branchLines(s, p) : List.of();
        List<VendorLine> vendors = organisation ? vendorLines(s, pc) : List.of();
        List<MonthCost> trend = organisation ? trend(s, p, today) : List.of();
        return new Summary(organisation ? "organisation" : "branch", branchId, s.sector(), overdue, dueWeek, byStatus, faults, out,
                downHours.setScale(1, RoundingMode.HALF_UP), costMonth, costly.stream().limit(5).toList(),
                costly.stream().filter(CostlyAsset::repairOrReplace).limit(50).toList(), branchLines, vendors, trend);
    }

    /** Each branch in reach, its own and its descendants' figures added up (the tree). */
    private List<BranchLine> branchLines(Scope s, Map<String, Object> p) {
        Map<String, Object> q = new HashMap<>(p);
        q.put("org", CurrentUser.organisationId());
        return cs.sql("""
                        SELECT b.id, b.name, b.parent_id,
                          (SELECT count(*) FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch wb ON wb.id = w.branch_id
                             WHERE w.deleted_at IS NULL AND wb.path <@ b.path AND w.status IN\s""" + OPEN + " AND " + s.where() + """
                          ) AS open_n,
                          (SELECT count(*) FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch wb ON wb.id = w.branch_id
                             WHERE w.deleted_at IS NULL AND wb.path <@ b.path AND w.status IN\s""" + OPEN + " AND w.completion_due_at < :now AND " + s.where() + """
                          ) AS overdue_n,
                          (SELECT count(*) FROM fault_request f JOIN asset a ON a.id = f.asset_id JOIN branch fb ON fb.id = f.branch_id
                             WHERE f.deleted_at IS NULL AND f.status = 'NEW' AND fb.path <@ b.path AND\s""" + s.whereAsset().replace("a.branch_id", "f.branch_id") + """
                          ) AS faults_n,
                          (SELECT count(*) FROM downtime d JOIN asset a ON a.id = d.asset_id JOIN branch db ON db.id = a.branch_id
                             WHERE d.deleted_at IS NULL AND d.ended_at IS NULL AND db.path <@ b.path AND\s""" + s.whereAsset() + """
                          ) AS out_n,
                          (SELECT COALESCE(sum(""" + COST + """
                          ), 0) FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch wb ON wb.id = w.branch_id
                             WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED') AND wb.path <@ b.path
                               AND w.created_at >= :month AND\s""" + s.where() + """
                          ) AS cost_month,
                          (SELECT COALESCE(sum(EXTRACT(EPOCH FROM (COALESCE(d.ended_at, :now) - GREATEST(d.started_at, :month))) / 3600), 0)
                             FROM downtime d JOIN asset a ON a.id = d.asset_id JOIN branch db ON db.id = a.branch_id
                             WHERE d.deleted_at IS NULL AND (d.ended_at IS NULL OR d.ended_at > :month) AND db.path <@ b.path AND\s""" + s.whereAsset() + """
                          ) AS down_hours
                        FROM branch b WHERE b.organisation_id = :org AND b.deleted_at IS NULL""" + s.branchFilter() + " ORDER BY b.path")
                .params(q)
                .list(r -> new BranchLine((UUID) r.get(0), r.getString(1), (UUID) r.get(2), r.getLong(3), r.getLong(4), r.getLong(5),
                        r.getLong(6), (BigDecimal) r.get(7), ((BigDecimal) r.get(8)).setScale(1, RoundingMode.HALF_UP)));
    }

    private List<VendorLine> vendorLines(Scope s, Map<String, Object> p) {
        return cs.sql("SELECT w.vendor_id, t.name, count(*) AS n, count(*) FILTER (WHERE w.sla_response_met) AS r_met,"
                        + " count(*) FILTER (WHERE w.sla_response_met = false) AS r_missed, count(*) FILTER (WHERE w.sla_resolution_met) AS c_met,"
                        + " count(*) FILTER (WHERE w.sla_resolution_met = false) AS c_missed, COALESCE(sum(" + COST + "), 0) AS cost"
                        + " FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN third_party t ON t.id = w.vendor_id"
                        + " WHERE w.deleted_at IS NULL AND w.vendor_id IS NOT NULL AND w.created_at >= :since AND " + s.where()
                        + " GROUP BY w.vendor_id, t.name ORDER BY t.name").params(p)
                .list(r -> new VendorLine((UUID) r.get(0), r.getString(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5),
                        r.getLong(6), (BigDecimal) r.get(7)));
    }

    /** The cost of each of the last 12 months (this one included), by the month the work was created. */
    private List<MonthCost> trend(Scope s, Map<String, Object> p, LocalDate today) {
        Map<String, Object> q = new HashMap<>(p);
        LocalDate first = today.withDayOfMonth(1).minusMonths(11);
        q.put("from", first.atStartOfDay(ZONE).toOffsetDateTime());
        Map<String, BigDecimal> byMonth = new HashMap<>();
        cs.sql("SELECT to_char(w.created_at AT TIME ZONE 'Africa/Accra', 'YYYY-MM') AS month, COALESCE(sum(" + COST + "), 0) AS cost"
                        + " FROM work_order w JOIN asset a ON a.id = w.asset_id WHERE w.deleted_at IS NULL"
                        + " AND w.status NOT IN ('CANCELLED', 'REJECTED') AND w.created_at >= :from AND " + s.where() + " GROUP BY 1").params(q)
                .list(r -> byMonth.put(r.getString(0), (BigDecimal) r.get(1)));
        List<MonthCost> out = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String m = first.plusMonths(i).toString().substring(0, 7);
            out.add(new MonthCost(m, byMonth.getOrDefault(m, BigDecimal.ZERO)));
        }
        return out;
    }

    // ---- scope (reach, the branch switcher, the sector switcher)

    /** The SQL conditions of the caller's reach and the switchers (on {@code w} work orders and {@code a} assets). */
    record Scope(String where, String whereAsset, String branchFilter, Map<String, Object> params, String sector) {
    }

    Scope scope(UUID branchId, String sectorIn) {
        List<String> w = new ArrayList<>();
        List<String> wa = new ArrayList<>();
        String branchFilter = "";
        Map<String, Object> p = new HashMap<>();
        BranchScope reach = access.scope();
        if (!reach.all()) {
            List<UUID> ids = branches.reachableIds(reach);
            p.put("reach", ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
            w.add("w.branch_id IN (:reach)");
            wa.add("a.branch_id IN (:reach)");
            branchFilter += " AND b.id IN (:reach)";
        }
        if (branchId != null) {
            p.put("branchPath", branches.getReachable(branchId).getPath());
            p.put("org2", CurrentUser.organisationId());
            String sub = "(SELECT x.id FROM branch x WHERE x.organisation_id = :org2 AND x.path <@ CAST(:branchPath AS ltree))";
            w.add("w.branch_id IN " + sub);
            wa.add("a.branch_id IN " + sub);
            branchFilter += " AND b.path <@ CAST(:branchPath AS ltree)";
        }
        String sector = sectorIn == null || sectorIn.isBlank() ? null : sectorIn.strip().toUpperCase(Locale.ROOT);
        SectorScope sectors = access.sectorScope();
        if (sector != null) {
            access.requireSector(sector);
            p.put("sector", sector);
            w.add("a.sector_code = :sector");
            wa.add("a.sector_code = :sector");
        } else if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            p.put("sectors", codes.isEmpty() ? List.of("") : codes);
            w.add("a.sector_code IN (:sectors)");
            wa.add("a.sector_code IN (:sectors)");
        }
        // a technician's dashboard is their own work
        if (RequestContextRole.technician()) {
            p.put("me", CurrentUser.membershipId());
            w.add("w.assignee_membership_id = :me");
        }
        return new Scope(w.isEmpty() ? "true" : String.join(" AND ", w), wa.isEmpty() ? "true" : String.join(" AND ", wa), branchFilter, p,
                sector);
    }

    /** Whether the caller is a Technician. */
    static final class RequestContextRole {
        static boolean technician() {
            return com.pointregister.utils.RequestContext.find().map(c -> "TECHNICIAN".equals(c.role())).orElse(false);
        }
    }

    // ---- helpers

    private List<WorkLine> work(String where, Map<String, Object> params, String order, int limit) {
        return cs.sql("SELECT w.id, w.number, w.type, w.priority, w.status, w.title, w.created_at, w.completed_at, w.completion_due_at, "
                        + COST + " AS cost FROM work_order w WHERE w.deleted_at IS NULL AND " + where + " ORDER BY " + order + " LIMIT " + limit)
                .params(params)
                .list(r -> new WorkLine((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5),
                        offset(r.get(6)), offset(r.get(7)), offset(r.get(8)), (BigDecimal) r.get(9)));
    }

    private BigDecimal cost(String where, Map<String, Object> params) {
        return costSql(where, params);
    }

    private BigDecimal costSql(String where, Map<String, Object> params) {
        BigDecimal v = cs.sql("SELECT COALESCE(sum(" + COST + "), 0) FROM work_order w JOIN asset a ON a.id = w.asset_id"
                        + " WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED') AND " + where)
                .params(params).scalar(BigDecimal.class);
        return v == null ? BigDecimal.ZERO : v.setScale(2, RoundingMode.HALF_UP);
    }

    private long count(String sql, Map<String, Object> params) {
        Long n = cs.sql(sql).params(params).scalar(Long.class);
        return n == null ? 0 : n;
    }

    static OffsetDateTime offset(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof Instant i) return i.atOffset(ZoneOffset.UTC);
        if (v instanceof java.sql.Timestamp t) return t.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }

    static LocalDate localDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        return null;
    }
}
