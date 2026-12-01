package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.application.OrganisationService;
import com.pointregister.report.application.ReportDocument;
import com.pointregister.report.application.ReportDocument.Fact;
import com.pointregister.report.application.ReportDocument.TableBuilder;
import com.pointregister.report.application.ReportLayouts;
import com.pointregister.report.application.ReportWriter;
import com.pointregister.utils.AppTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * The maintenance reports, PDF (designed, watermarked) or Excel, within the caller's reach and the switchers (a branch
 * and those below it, a sector):
 * <ul>
 *   <li>overdue: open work past its completion target, or preventive work past its due date;</li>
 *   <li>work-orders: the register of a period (by created date), every status and type;</li>
 *   <li>costs: labour, parts, vendor and other by asset, category, branch and vendor, for a period;</li>
 *   <li>repair-replace: assets whose 12-month cost is above the setting's % of their cost;</li>
 *   <li>downtime: hours down and uptime by asset, category and cause, for a period (operating hours counted);</li>
 *   <li>vendors: each vendor's work and service levels met or missed, for a period;</li>
 *   <li>stock (on hand and value), part-movements (a period) and below-minimum, for the stores in reach;</li>
 *   <li>calibration: the calibration plans' assets, their last and next due date and last work order.</li>
 * </ul>
 * A period defaults to the last 30 days.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MaintenanceReports {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final int MAX_ROWS = 5000;
    private static final String COST_PARTS = """
            SELECT w.id AS wid,
              (SELECT COALESCE(sum(l.amount), 0) FROM work_order_labour l WHERE l.work_order_id = w.id AND l.deleted_at IS NULL) AS labour,
              (SELECT COALESCE(sum(c.amount), 0) FROM work_order_cost c WHERE c.work_order_id = w.id AND c.deleted_at IS NULL AND c.kind = 'PARTS') AS parts,
              (SELECT COALESCE(sum(c.amount), 0) FROM work_order_cost c WHERE c.work_order_id = w.id AND c.deleted_at IS NULL AND c.kind = 'VENDOR') AS vendor,
              (SELECT COALESCE(sum(c.amount), 0) FROM work_order_cost c WHERE c.work_order_id = w.id AND c.deleted_at IS NULL AND c.kind = 'OTHER') AS other
            FROM work_order w""";

    public enum Type { OVERDUE, WORK_ORDERS, COSTS, REPAIR_REPLACE, DOWNTIME, VENDORS, STOCK, PART_MOVEMENTS, BELOW_MINIMUM, CALIBRATION }

    public record File(String fileName, String contentType, byte[] bytes) {
    }

    private final CrudService cs;
    private final MaintenanceInsights insights;
    private final PartsService parts;
    private final MaintenanceSettingsService settings;
    private final OrganisationService organisations;

    public MaintenanceReports(CrudService cs, MaintenanceInsights insights, PartsService parts, MaintenanceSettingsService settings,
                              OrganisationService organisations) {
        this.cs = cs;
        this.insights = insights;
        this.parts = parts;
        this.settings = settings;
        this.organisations = organisations;
    }

    /** {@code GET /reports/maintenance/{type}}. 400 {@code FORMAT_INVALID}, {@code PERIOD_INVALID}; 404 {@code REPORT_NOT_FOUND}. */
    public File report(String typeName, String format, LocalDate from, LocalDate to, UUID branchId, String sector) {
        Type type = type(typeName);
        ReportWriter.Format f = ReportWriter.Format.of(format);
        if (f == null) throw new ApiError(HttpStatus.BAD_REQUEST, "The format is pdf or xlsx.", "FORMAT_INVALID");
        LocalDate today = AppTime.now().atZoneSameInstant(MaintenanceInsights.ZONE).toLocalDate();
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(30);
        if (start.isAfter(end) || start.isBefore(end.minusYears(5))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a period of at most 5 years, from before to.", "PERIOD_INVALID");
        }
        MaintenanceInsights.Scope s = insights.scope(branchId, sector);
        Period period = new Period(start, end, start.atStartOfDay(MaintenanceInsights.ZONE).toOffsetDateTime(),
                end.plusDays(1).atStartOfDay(MaintenanceInsights.ZONE).toOffsetDateTime());
        ReportDocument d = switch (type) {
            case OVERDUE -> overdue(s, today);
            case WORK_ORDERS -> workOrders(s, period);
            case COSTS -> costs(s, period);
            case REPAIR_REPLACE -> repairReplace(s);
            case DOWNTIME -> downtime(s, period);
            case VENDORS -> vendors(s, period);
            case STOCK -> stock(branchId);
            case PART_MOVEMENTS -> partMovements(branchId, period);
            case BELOW_MINIMUM -> belowMinimum(branchId);
            case CALIBRATION -> calibration(s);
        };
        String name = "maintenance-" + type.name().toLowerCase(Locale.ROOT).replace('_', '-') + "-" + today + "." + f.extension;
        return new File(name, f.contentType, ReportWriter.write(d, f));
    }

    static Type type(String s) {
        try {
            return Type.valueOf(s.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (RuntimeException e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "There is no maintenance report called " + s + ".", "REPORT_NOT_FOUND");
        }
    }

    private record Period(LocalDate from, LocalDate to, OffsetDateTime start, OffsetDateTime end) {
    }

    // ---- work

    private ReportDocument overdue(MaintenanceInsights.Scope s, LocalDate today) {
        Map<String, Object> p = new HashMap<>(s.params());
        p.put("now", AppTime.now());
        p.put("today", today);
        TableBuilder t = new TableBuilder("Overdue work", ReportLayouts.MAINT_OVERDUE);
        List<Object[]> rows = cs.sql("""
                        SELECT w.number, w.type, a.code, a.name AS asset_name, b.name AS branch_name, w.assignee_membership_id, w.completion_due_at, w.due_date
                        FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch b ON b.id = w.branch_id
                        WHERE w.deleted_at IS NULL AND w.status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')
                          AND (w.completion_due_at < :now OR (w.type = 'PREVENTIVE' AND w.due_date < :today)) AND\s""" + s.where()
                        + " ORDER BY COALESCE(w.completion_due_at::date, w.due_date) LIMIT " + MAX_ROWS)
                .params(p).list(r -> new Object[]{r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), r.get(6), r.get(7)});
        Map<UUID, String> names = memberNames(rows.stream().map(r -> (UUID) r[5]).filter(Objects::nonNull).toList());
        for (Object[] r : rows) {
            OffsetDateTime dueAt = MaintenanceInsights.offset(r[6]);
            LocalDate due = dueAt != null ? dueAt.atZoneSameInstant(MaintenanceInsights.ZONE).toLocalDate() : MaintenanceInsights.localDate(r[7]);
            t.row(r[0], label((String) r[1]), r[2], r[3], r[4], names.get((UUID) r[5]), due == null ? null : DAY.format(due),
                    due == null ? null : java.time.temporal.ChronoUnit.DAYS.between(due, today));
        }
        return doc("Overdue maintenance", List.of(new Fact("Work orders", String.valueOf(rows.size()))), t);
    }

    private ReportDocument workOrders(MaintenanceInsights.Scope s, Period period) {
        Map<String, Object> p = periodParams(s, period);
        TableBuilder t = new TableBuilder("Work orders", ReportLayouts.MAINT_WORK_ORDERS);
        BigDecimal[] total = {BigDecimal.ZERO};
        int[] n = {0};
        cs.sql("SELECT w.number, w.type, w.priority, w.status, a.code, a.name AS asset_name, b.name AS branch_name, w.created_at, "
                        + "w.completion_due_at, w.completed_at, x.labour + x.parts + x.vendor + x.other AS cost FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch b ON b.id = w.branch_id"
                        + " JOIN (" + COST_PARTS + ") x ON x.wid = w.id"
                        + " WHERE w.deleted_at IS NULL AND w.created_at >= :start AND w.created_at < :end AND " + s.where()
                        + " ORDER BY w.created_at LIMIT " + MAX_ROWS).params(p)
                .list(r -> {
                    BigDecimal cost = (BigDecimal) r.get(10);
                    total[0] = total[0].add(cost);
                    n[0]++;
                    t.row(r.get(0), label(r.getString(1)), label(r.getString(2)), label(r.getString(3)), r.get(4), r.get(5), r.get(6),
                            when(r.get(7)), when(r.get(8)), when(r.get(9)), cost);
                    return null;
                });
        return doc("Work order register", List.of(periodFact(period), new Fact("Work orders", String.valueOf(n[0])),
                new Fact("Cost", money(total[0]))), t);
    }

    private ReportDocument costs(MaintenanceInsights.Scope s, Period period) {
        Map<String, Object> p = periodParams(s, period);
        String base = " FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN (" + COST_PARTS + ") x ON x.wid = w.id";
        String where = " WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED') AND w.created_at >= :start"
                + " AND w.created_at < :end AND " + s.where();
        String sums = ", count(*) AS n, sum(x.labour) AS labour, sum(x.parts) AS parts, sum(x.vendor) AS vendor, sum(x.other) AS other,"
                + " sum(x.labour + x.parts + x.vendor + x.other) AS total";
        List<ReportDocument.Table> tables = new ArrayList<>();
        tables.add(costTable("By asset", "SELECT a.code || ' ' || a.name AS grp" + sums + base + where + " GROUP BY a.code, a.name ORDER BY 7 DESC", p));
        tables.add(costTable("By category", "SELECT c.name AS grp" + sums + base + " JOIN asset_category c ON c.id = a.category_id" + where
                + " GROUP BY c.name ORDER BY 7 DESC", p));
        tables.add(costTable("By branch", "SELECT b.name AS grp" + sums + base + " JOIN branch b ON b.id = w.branch_id" + where
                + " GROUP BY b.name ORDER BY 7 DESC", p));
        tables.add(costTable("By vendor", "SELECT COALESCE(t.name, 'In-house') AS grp" + sums + base + " LEFT JOIN third_party t ON t.id = w.vendor_id"
                + where + " GROUP BY COALESCE(t.name, 'In-house') ORDER BY 7 DESC", p));
        return new ReportDocument("Maintenance cost", orgName(), List.of(periodFact(period)), tables);
    }

    private ReportDocument.Table costTable(String name, String sql, Map<String, Object> p) {
        TableBuilder t = new TableBuilder(name, ReportLayouts.MAINT_COSTS);
        cs.sql(sql + " LIMIT " + MAX_ROWS).params(p).list(r -> {
            t.row(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), r.get(6));
            return null;
        });
        return t.build();
    }

    private ReportDocument repairReplace(MaintenanceInsights.Scope s) {
        Map<String, Object> p = new HashMap<>(s.params());
        p.put("since", AppTime.now().minusMonths(12));
        BigDecimal percent = settings.current(com.pointregister.utils.CurrentUser.organisationId()).getRepairReplacePercent();
        TableBuilder t = new TableBuilder("Repair-or-replace candidates", ReportLayouts.MAINT_REPAIR_REPLACE);
        int[] n = {0};
        cs.sql("SELECT a.code, a.name AS asset_name, b.name AS branch_name, a.acquisition_cost, sum(x.labour + x.parts + x.vendor + x.other) AS cost"
                        + " FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN branch b ON b.id = a.branch_id JOIN (" + COST_PARTS + ") x ON x.wid = w.id"
                        + " WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED') AND w.created_at >= :since AND " + s.where()
                        + " GROUP BY a.code, a.name, b.name, a.acquisition_cost ORDER BY cost DESC LIMIT " + MAX_ROWS).params(p)
                .list(r -> {
                    BigDecimal assetCost = (BigDecimal) r.get(3);
                    BigDecimal cost = (BigDecimal) r.get(4);
                    BigDecimal threshold = MaintenanceInsights.threshold(assetCost, percent);
                    if (MaintenanceInsights.repairOrReplace(cost, threshold)) {
                        n[0]++;
                        t.row(r.get(0), r.get(1), r.get(2), assetCost, cost, threshold,
                                cost.multiply(BigDecimal.valueOf(100)).divide(assetCost, 1, RoundingMode.HALF_UP));
                    }
                    return null;
                });
        return doc("Repair-or-replace candidates", List.of(new Fact("Threshold", percent.stripTrailingZeros().toPlainString()
                + "% of the asset's cost over 12 months"), new Fact("Assets", String.valueOf(n[0]))), t);
    }

    // ---- downtime and vendors

    private ReportDocument downtime(MaintenanceInsights.Scope s, Period period) {
        Map<String, Object> p = periodParams(s, period);
        record AssetDown(UUID id, String label, UUID categoryId, String category) {
        }
        List<AssetDown> assets = cs.sql("""
                        SELECT DISTINCT a.id, a.code || ' ' || a.name AS label, a.category_id, c.name AS category FROM downtime d JOIN asset a ON a.id = d.asset_id
                        JOIN asset_category c ON c.id = a.category_id
                        WHERE d.deleted_at IS NULL AND d.started_at < :end AND (d.ended_at IS NULL OR d.ended_at > :start) AND\s"""
                        + s.whereAsset() + " LIMIT " + MAX_ROWS).params(p)
                .list(r -> new AssetDown((UUID) r.get(0), r.getString(1), (UUID) r.get(2), r.getString(3)));
        TableBuilder byAsset = new TableBuilder("By asset", ReportLayouts.MAINT_DOWNTIME);
        Map<String, double[]> byCategory = new TreeMap<>();
        for (AssetDown a : assets) {
            UptimeRules.Uptime u = insights.uptime(a.id(), a.categoryId(), period.start(), period.end());
            long events = Optional.ofNullable(cs.sql("""
                            SELECT count(*) FROM downtime WHERE asset_id = :a AND deleted_at IS NULL AND started_at < :end
                            AND (ended_at IS NULL OR ended_at > :start)""").param("a", a.id()).param("start", period.start())
                    .param("end", period.end()).scalar(Long.class)).orElse(0L);
            byAsset.row(a.label(), events, u.downHours(), u.scheduledHours(), u.percent());
            double[] c = byCategory.computeIfAbsent(a.category(), k -> new double[3]);
            c[0] += events;
            c[1] += u.downHours();
            c[2] += u.scheduledHours();
        }
        TableBuilder cat = new TableBuilder("By category (assets with downtime)", ReportLayouts.MAINT_DOWNTIME);
        byCategory.forEach((k, v) -> cat.row(k, (long) v[0], round(v[1]), round(v[2]), v[2] == 0 ? null : round(100 * (1 - v[1] / v[2]))));
        TableBuilder cause = new TableBuilder("By cause (wall-clock hours)", ReportLayouts.MAINT_DOWNTIME);
        cs.sql("SELECT d.cause, count(*) AS n, COALESCE(sum(EXTRACT(EPOCH FROM (LEAST(COALESCE(d.ended_at, :end), :end) - GREATEST(d.started_at, :start))) / 3600), 0) AS hours"
                        + " FROM downtime d JOIN asset a ON a.id = d.asset_id WHERE d.deleted_at IS NULL AND d.started_at < :end"
                        + " AND (d.ended_at IS NULL OR d.ended_at > :start) AND " + s.whereAsset() + " GROUP BY d.cause ORDER BY 3 DESC").params(p)
                .list(r -> {
                    cause.row(label(r.getString(0)), r.get(1), ((BigDecimal) r.get(2)).setScale(1, RoundingMode.HALF_UP), null, null);
                    return null;
                });
        return new ReportDocument("Downtime and uptime", orgName(), List.of(periodFact(period),
                new Fact("Assets with downtime", String.valueOf(assets.size()))), List.of(byAsset.build(), cat.build(), cause.build()));
    }

    private ReportDocument vendors(MaintenanceInsights.Scope s, Period period) {
        Map<String, Object> p = periodParams(s, period);
        TableBuilder t = new TableBuilder("Vendors", ReportLayouts.MAINT_VENDORS);
        cs.sql("SELECT v.name, count(*) AS n, count(*) FILTER (WHERE w.sla_response_met) AS r_met,"
                        + " count(*) FILTER (WHERE w.sla_response_met = false) AS r_missed, count(*) FILTER (WHERE w.sla_resolution_met) AS c_met,"
                        + " count(*) FILTER (WHERE w.sla_resolution_met = false) AS c_missed, sum(x.labour + x.parts + x.vendor + x.other) AS cost"
                        + " FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN third_party v ON v.id = w.vendor_id JOIN (" + COST_PARTS + ") x ON x.wid = w.id"
                        + " WHERE w.deleted_at IS NULL AND w.created_at >= :start AND w.created_at < :end AND " + s.where()
                        + " GROUP BY v.name ORDER BY v.name").params(p)
                .list(r -> {
                    long met = r.getLong(2) + r.getLong(4);
                    long all = met + r.getLong(3) + r.getLong(5);
                    t.row(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), all == 0 ? null : round(100.0 * met / all), r.get(6));
                    return null;
                });
        return doc("Vendor service levels", List.of(periodFact(period)), t);
    }

    // ---- parts

    private ReportDocument stock(UUID branchId) {
        List<UUID> stores = parts.storesWithin(branchId);
        TableBuilder t = new TableBuilder("Stock on hand", ReportLayouts.MAINT_STOCK);
        BigDecimal[] total = {BigDecimal.ZERO};
        if (!stores.isEmpty()) {
            cs.sql("""
                            SELECT st.name AS store_name, p.part_number, p.name AS part_name, p.unit, s.quantity, s.avg_cost,
                                   s.quantity * s.avg_cost AS value, s.min_level
                            FROM part_stock s JOIN part p ON p.id = s.part_id JOIN store st ON st.id = s.store_id
                            WHERE s.store_id IN (:stores) AND s.deleted_at IS NULL AND s.quantity > 0 ORDER BY st.name, p.part_number""")
                    .param("stores", stores).list(r -> {
                        BigDecimal value = ((BigDecimal) r.get(6)).setScale(2, RoundingMode.HALF_UP);
                        total[0] = total[0].add(value);
                        t.row(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), value, r.get(7));
                        return null;
                    });
        }
        return doc("Stock on hand and valuation", List.of(new Fact("Value", money(total[0]))), t);
    }

    private ReportDocument partMovements(UUID branchId, Period period) {
        List<UUID> stores = parts.storesWithin(branchId);
        TableBuilder t = new TableBuilder("Part movements", ReportLayouts.MAINT_PART_MOVEMENTS);
        if (!stores.isEmpty()) {
            List<Object[]> rows = cs.sql("""
                            SELECT m.at, st.name AS store_name, p.part_number, p.name AS part_name, m.type, m.quantity, m.unit_cost, w.number,
                                   m.by_membership_id
                            FROM part_movement m JOIN part p ON p.id = m.part_id JOIN store st ON st.id = m.store_id
                            LEFT JOIN work_order w ON w.id = m.work_order_id
                            WHERE m.store_id IN (:stores) AND m.deleted_at IS NULL AND m.at >= :start AND m.at < :end ORDER BY m.at LIMIT\s""" + MAX_ROWS)
                    .param("stores", stores).param("start", period.start()).param("end", period.end())
                    .list(r -> new Object[]{r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), r.get(6), r.get(7), r.get(8)});
            Map<UUID, String> names = memberNames(rows.stream().map(r -> (UUID) r[8]).filter(Objects::nonNull).toList());
            for (Object[] r : rows) {
                BigDecimal q = (BigDecimal) r[5];
                BigDecimal c = (BigDecimal) r[6];
                t.row(when(r[0]), r[1], r[2], r[3], label((String) r[4]), q, c, c == null ? null : StockRules.value(q, c), r[7],
                        names.get((UUID) r[8]));
            }
        }
        return doc("Part movements", List.of(periodFact(period)), t);
    }

    private ReportDocument belowMinimum(UUID branchId) {
        List<UUID> stores = parts.storesWithin(branchId);
        TableBuilder t = new TableBuilder("Below minimum", ReportLayouts.MAINT_BELOW_MINIMUM);
        if (!stores.isEmpty()) {
            cs.sql("""
                            SELECT st.name AS store_name, p.part_number, p.name AS part_name, s.quantity, s.min_level, s.reorder_level
                            FROM part_stock s JOIN part p ON p.id = s.part_id JOIN store st ON st.id = s.store_id
                            WHERE s.store_id IN (:stores) AND s.deleted_at IS NULL AND s.min_level IS NOT NULL AND s.quantity < s.min_level
                            ORDER BY st.name, p.part_number""")
                    .param("stores", stores).list(r -> {
                        BigDecimal q = (BigDecimal) r.get(3);
                        t.row(r.get(0), r.get(1), r.get(2), q, r.get(4), r.get(5),
                                StockRules.reorderSuggestion(q, (BigDecimal) r.get(4), (BigDecimal) r.get(5)));
                        return null;
                    });
        }
        return doc("Parts below minimum", List.of(), t);
    }

    // ---- calibration (healthcare)

    private ReportDocument calibration(MaintenanceInsights.Scope s) {
        TableBuilder t = new TableBuilder("Calibration register", ReportLayouts.MAINT_CALIBRATION);
        cs.sql("""
                        SELECT a.code, a.name AS asset_name, b.name AS branch_name, pl.name AS plan_name, ps.last_done_at, ps.next_due_date,
                          (SELECT w.number FROM work_order w WHERE w.plan_id = pl.id AND w.asset_id = a.id AND w.status IN ('COMPLETED', 'CLOSED')
                             ORDER BY w.completed_at DESC NULLS LAST LIMIT 1) AS last_number
                        FROM plan_asset_state ps JOIN maintenance_plan pl ON pl.id = ps.plan_id JOIN asset a ON a.id = ps.asset_id
                        JOIN branch b ON b.id = a.branch_id
                        WHERE pl.plan_type = 'CALIBRATION' AND pl.deleted_at IS NULL AND ps.deleted_at IS NULL AND\s""" + s.whereAsset()
                        + " ORDER BY ps.next_due_date NULLS LAST, a.code LIMIT " + MAX_ROWS).params(s.params())
                .list(r -> {
                    LocalDate last = MaintenanceInsights.localDate(r.get(4));
                    LocalDate next = MaintenanceInsights.localDate(r.get(5));
                    t.row(r.get(0), r.get(1), r.get(2), r.get(3), last == null ? null : DAY.format(last), next == null ? null : DAY.format(next), r.get(6));
                    return null;
                });
        return doc("Calibration register", List.of(), t);
    }

    // ---- helpers

    private ReportDocument doc(String title, List<Fact> facts, TableBuilder t) {
        return new ReportDocument(title, orgName(), facts, List.of(t.build()));
    }

    private Map<String, Object> periodParams(MaintenanceInsights.Scope s, Period period) {
        Map<String, Object> p = new HashMap<>(s.params());
        p.put("start", period.start());
        p.put("end", period.end());
        return p;
    }

    private static Fact periodFact(Period p) {
        return new Fact("Period", DAY.format(p.from()) + " to " + DAY.format(p.to()));
    }

    private Map<UUID, String> memberNames(List<UUID> ids) {
        Map<UUID, String> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        cs.sql("SELECT m.id, COALESCE(NULLIF(btrim(u.full_name), ''), u.email::text) FROM membership m JOIN app_user u ON u.id = m.user_id"
                        + " WHERE m.id IN (:ids)").param("ids", ids.stream().distinct().toList())
                .list(r -> out.put((UUID) r.get(0), r.getString(1)));
        return out;
    }

    private String orgName() {
        return organisations.current().getName();
    }

    private static String when(Object v) {
        OffsetDateTime t = MaintenanceInsights.offset(v);
        return t == null ? null : WHEN.format(t.atZoneSameInstant(MaintenanceInsights.ZONE));
    }

    private static String label(String code) {
        if (code == null || code.isEmpty()) return code;
        String s = code.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String money(BigDecimal v) {
        return v == null ? "" : String.format(Locale.ENGLISH, "%,.2f", v);
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
