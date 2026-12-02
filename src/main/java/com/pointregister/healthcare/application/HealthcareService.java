package com.pointregister.healthcare.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.application.MaintenanceInsights;
import com.pointregister.maintenance.application.UptimeRules;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * The Healthcare pack (Phase 9): uptime by department (UPTIME_BY_DEPARTMENT), the calibration schedule (CALIBRATION)
 * and vendor service levels (VENDOR_SERVICE_LEVELS). All three read what maintenance records (downtime, calibration
 * plans and work orders, vendors' SLA results) for the HEALTHCARE sector's devices in reach; nothing is stored here.
 * Each answers 404 FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class HealthcareService {
    static final String SECTOR = "HEALTHCARE";
    private static final int MAX_DEVICES = 2000;
    private static final String OPEN = "('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')";

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final SectorFeatures features;
    private final MaintenanceInsights insights;

    public HealthcareService(CrudService cs, AccessService access, BranchService branches, SectorFeatures features, MaintenanceInsights insights) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.features = features;
        this.insights = insights;
    }

    public record DepartmentUptime(String department, int devices, int downNow, double scheduledHours, double downHours, int events,
                                   Double uptime) {
    }

    public record DeviceUptime(UUID assetId, String code, String name, String department, String status, double scheduledHours,
                               double downHours, int events, Double uptime) {
    }

    /** {@code devices}: a department's every device when one is asked for, else the 20 lowest with downtime. */
    public record Uptime(LocalDate from, LocalDate to, int deviceCount, Double uptime, List<DepartmentUptime> departments,
                         List<DeviceUptime> devices) {
    }

    public record CalibrationLine(UUID assetId, String code, String name, String department, String riskClass, String criticality,
                                  UUID branchId, String branchName, String planName, LocalDate lastCalibrated, LocalDate nextDue,
                                  String dueFrom, HealthcareRules.CalibrationState state, Integer daysLeft, UUID lastWorkOrderId,
                                  String lastWorkOrderNumber, UUID certificateMediaId, UUID openWorkOrderId, String openWorkOrderNumber) {
    }

    public record Calibration(int overdue, int dueSoon, int ok, int notPlanned, List<CalibrationLine> devices) {
    }

    public record VendorLevel(UUID vendorId, String vendorName, int activeContracts, LocalDate contractEnds, int workOrders, int open,
                              long responseMet, long responseMissed, Double responseRate, long resolutionMet, long resolutionMissed,
                              Double resolutionRate, Double avgResponseHours, Double avgResolutionHours, double downtimeHours) {
    }

    public record VendorLevels(LocalDate from, LocalDate to, List<VendorLevel> vendors) {
    }

    public record VendorWorkOrder(UUID id, String number, String type, String priority, String status, UUID assetId, String assetCode,
                                  String assetName, String department, OffsetDateTime createdAt, OffsetDateTime responseDueAt,
                                  OffsetDateTime startedAt, OffsetDateTime completionDueAt, OffsetDateTime completedAt, Boolean responseMet,
                                  Boolean resolutionMet) {
    }

    // ---- uptime by department

    /**
     * {@code GET /healthcare/uptime}: the devices' uptime over a period (a month back by default) by department, from their
     * downtime and their categories' operating hours. With {@code department}, every device of it; otherwise the 20 with
     * the lowest uptime.
     */
    public Uptime uptime(LocalDate fromIn, LocalDate toIn, UUID branchId, String sector, String department) {
        require("UPTIME_BY_DEPARTMENT", "Uptime by department");
        LocalDate[] period = HealthcareRules.period(fromIn, toIn, AppTime.today());
        OffsetDateTime from = period[0].atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime end = period[1].plusDays(1).atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime now = AppTime.now();
        OffsetDateTime to = end.isAfter(now) ? now : end;
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        record Device(UUID id, String code, String name, UUID category, String department, String status) {
        }
        List<Device> devices = cs.sql("SELECT a.id AS id, a.code AS code, a.name AS name, a.category_id AS category, a.attributes ->> 'department' AS dept,"
                        + " a.status AS status FROM asset a WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')"
                        + where + " ORDER BY a.code LIMIT " + MAX_DEVICES).params(p)
                .list(r -> new Device((UUID) r.get(0), r.getString(1), r.getString(2), (UUID) r.get(3), HealthcareRules.department(r.getString(4)),
                        r.getString(5)));
        Map<UUID, List<UptimeRules.Down>> downs = new HashMap<>();
        if (!devices.isEmpty() && to.isAfter(from)) {
            cs.sql("SELECT d.asset_id AS asset, d.started_at AS started, d.ended_at AS ended FROM downtime d WHERE d.deleted_at IS NULL"
                            + " AND d.asset_id IN (:assets) AND d.started_at < :to AND (d.ended_at IS NULL OR d.ended_at > :from)")
                    .param("assets", devices.stream().map(Device::id).toList()).param("from", from).param("to", to)
                    .list(r -> downs.computeIfAbsent((UUID) r.get(0), k -> new ArrayList<>()).add(new UptimeRules.Down(offset(r.get(1)), offset(r.get(2)))));
        }
        Map<UUID, UptimeRules.Schedule> schedules = new HashMap<>();
        Map<String, double[]> byDepartment = new TreeMap<>();
        List<DeviceUptime> lines = new ArrayList<>();
        double scheduled = 0, down = 0;
        for (Device d : devices) {
            List<UptimeRules.Down> mine = downs.getOrDefault(d.id(), List.of());
            UptimeRules.Uptime u = to.isAfter(from)
                    ? UptimeRules.uptime(schedules.computeIfAbsent(d.category(), insights::scheduleOf), mine, from, to, AppTime.ZONE)
                    : new UptimeRules.Uptime(0, 0, null);
            double[] t = byDepartment.computeIfAbsent(d.department(), k -> new double[5]);
            t[0]++;
            if ("UNDER_REPAIR".equals(d.status())) t[1]++;
            t[2] += u.scheduledHours();
            t[3] += u.downHours();
            t[4] += mine.size();
            scheduled += u.scheduledHours();
            down += u.downHours();
            lines.add(new DeviceUptime(d.id(), d.code(), d.name(), d.department(), d.status(), HealthcareRules.round(u.scheduledHours()),
                    HealthcareRules.round(u.downHours()), mine.size(), HealthcareRules.uptime(u.scheduledHours(), u.downHours())));
        }
        List<DepartmentUptime> departments = new ArrayList<>();
        byDepartment.forEach((k, t) -> departments.add(new DepartmentUptime(k, (int) t[0], (int) t[1], HealthcareRules.round(t[2]),
                HealthcareRules.round(t[3]), (int) t[4], HealthcareRules.uptime(t[2], t[3]))));
        // the departments with the lowest uptime first; those with nothing scheduled last
        departments.sort(Comparator.comparing((DepartmentUptime x) -> x.uptime() == null ? 101.0 : x.uptime()).thenComparing(DepartmentUptime::department));
        Comparator<DeviceUptime> worst = Comparator.comparing((DeviceUptime x) -> x.uptime() == null ? 101.0 : x.uptime())
                .thenComparing(DeviceUptime::code, Comparator.nullsLast(Comparator.naturalOrder()));
        List<DeviceUptime> shown = department == null || department.isBlank()
                ? lines.stream().filter(x -> x.events() > 0).sorted(worst).limit(20).toList()
                : lines.stream().filter(x -> x.department().equalsIgnoreCase(department.strip())).sorted(worst).toList();
        return new Uptime(period[0], period[1], devices.size(), HealthcareRules.uptime(scheduled, down), departments, shown);
    }

    // ---- the calibration schedule

    /**
     * {@code GET /healthcare/calibration}: the medical devices and cold chain (and any device with a calibration plan or a
     * calibration due date), each with its next calibration (the calibration plan's due date, else the device's
     * Calibration due field), its last calibration work order and certificate, and an open one. Soonest due first.
     */
    public Calibration calibration(HealthcareRules.CalibrationState state, Integer dueWithin, UUID branchId, String sector, String department) {
        require("CALIBRATION", "Calibration schedule");
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        LocalDate today = AppTime.today();
        List<CalibrationLine> all = cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.name AS name, a.attributes ->> 'department' AS dept, a.attributes ->> 'risk_class' AS risk,
                               a.attributes ->> 'criticality' AS crit, a.branch_id AS branch_id, b.name AS branch_name, ps.plan_name AS plan_name,
                               ps.last_done_at AS last_done, ps.next_due_date AS next_due, a.attributes ->> 'calibration_due' AS field_due,
                               lw.id AS last_id, lw.number AS last_number, lw.completed_at AS last_completed, cert.id AS cert_id,
                               ow.id AS open_id, ow.number AS open_number
                        FROM asset a JOIN branch b ON b.id = a.branch_id
                        LEFT JOIN LATERAL (SELECT pl.id AS plan_id, pl.name AS plan_name, s.last_done_at, s.next_due_date FROM plan_asset_state s
                             JOIN maintenance_plan pl ON pl.id = s.plan_id
                             WHERE s.asset_id = a.id AND pl.plan_type = 'CALIBRATION' AND pl.deleted_at IS NULL AND s.deleted_at IS NULL
                             ORDER BY s.next_due_date NULLS LAST LIMIT 1) ps ON true
                        LEFT JOIN LATERAL (SELECT w.id, w.number, w.completed_at FROM work_order w
                             WHERE w.asset_id = a.id AND w.type = 'CALIBRATION' AND w.status IN ('COMPLETED', 'CLOSED') AND w.deleted_at IS NULL
                             ORDER BY w.completed_at DESC NULLS LAST LIMIT 1) lw ON true
                        LEFT JOIN LATERAL (SELECT m.id FROM media m WHERE m.target_type = 'work_order' AND m.target_id = lw.id
                             AND m.kind = 'DOCUMENT' AND m.deleted_at IS NULL ORDER BY m.attached_at DESC NULLS LAST LIMIT 1) cert ON true
                        LEFT JOIN LATERAL (SELECT w.id, w.number FROM work_order w
                             WHERE w.asset_id = a.id AND w.type = 'CALIBRATION' AND w.status IN\s""" + OPEN + """
                              AND w.deleted_at IS NULL ORDER BY w.created_at DESC LIMIT 1) ow ON true
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                          AND (ps.plan_id IS NOT NULL OR a.attributes ->> 'calibration_due' IS NOT NULL
                               OR a.category_id IN (SELECT c.id FROM asset_category c JOIN asset_category top ON c.path <@ top.path
                                   WHERE top.sector_code = 'HEALTHCARE' AND top.code IN ('MEDICAL_EQUIPMENT', 'COLD_CHAIN') AND top.deleted_at IS NULL))
                        """ + where + " ORDER BY a.code LIMIT " + MAX_DEVICES)
                .params(p)
                .list(r -> {
                    LocalDate planDue = date(r.get(10));
                    LocalDate fieldDue = HealthcareRules.date(r.getString(11));
                    LocalDate next = planDue != null ? planDue : fieldDue;
                    LocalDate lastPlan = date(r.get(9));
                    OffsetDateTime lastWo = offset(r.get(14));
                    LocalDate lastDone = lastWo == null ? lastPlan
                            : max(lastPlan, lastWo.atZoneSameInstant(AppTime.ZONE).toLocalDate());
                    return new CalibrationLine((UUID) r.get(0), r.getString(1), r.getString(2), HealthcareRules.department(r.getString(3)),
                            r.getString(4), r.getString(5), (UUID) r.get(6), r.getString(7), r.getString(8), lastDone, next,
                            planDue != null ? "PLAN" : fieldDue != null ? "FIELD" : null, HealthcareRules.calibration(next, today),
                            HealthcareRules.daysLeft(next, today), (UUID) r.get(12), r.getString(13), (UUID) r.get(15), (UUID) r.get(16),
                            r.getString(17));
                });
        List<CalibrationLine> mine = all.stream()
                .filter(x -> department == null || department.isBlank() || x.department().equalsIgnoreCase(department.strip()))
                .filter(x -> dueWithin == null || (x.daysLeft() != null && x.daysLeft() <= dueWithin))
                .toList();
        int[] counts = new int[4];
        mine.forEach(x -> counts[x.state().ordinal()]++);
        List<CalibrationLine> shown = mine.stream()
                .filter(x -> state == null || x.state() == state)
                .sorted(Comparator.comparing(CalibrationLine::nextDue, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(CalibrationLine::code, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return new Calibration(counts[0], counts[1], counts[2], counts[3], shown);
    }

    // ---- vendor service levels

    /**
     * {@code GET /healthcare/vendors}: each vendor's work orders on the devices over a period (created in it): how many,
     * still open, response and resolution targets met or missed (and the rates), the average hours to start and to
     * complete, and the downtime while their work orders ran; with the contracts in force. Vendors with a contract in force
     * show even without work.
     */
    public VendorLevels vendors(LocalDate fromIn, LocalDate toIn, UUID branchId, String sector) {
        require("VENDOR_SERVICE_LEVELS", "Vendor service levels");
        LocalDate[] period = HealthcareRules.period(fromIn, toIn, AppTime.today());
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        Map<String, Object> scopeParams = new HashMap<>(p);
        OffsetDateTime start = period[0].atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime end = period[1].plusDays(1).atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime now = AppTime.now();
        p.put("start", start);
        p.put("end", end);
        p.put("dend", end.isAfter(now) ? now : end);
        Map<UUID, VendorLevel> levels = new LinkedHashMap<>();
        cs.sql("""
                        SELECT v.id AS vid, v.name AS vname, count(*) AS n,
                               count(*) FILTER (WHERE w.status IN\s""" + OPEN + """
                ) AS open_n,
                               count(*) FILTER (WHERE w.sla_response_met) AS r_met, count(*) FILTER (WHERE w.sla_response_met = false) AS r_missed,
                               count(*) FILTER (WHERE w.sla_resolution_met) AS c_met, count(*) FILTER (WHERE w.sla_resolution_met = false) AS c_missed,
                               avg(EXTRACT(EPOCH FROM (w.started_at - w.created_at)) / 3600) FILTER (WHERE w.started_at IS NOT NULL) AS resp_h,
                               avg(EXTRACT(EPOCH FROM (w.completed_at - w.created_at)) / 3600) FILTER (WHERE w.completed_at IS NOT NULL) AS done_h,
                               COALESCE(sum((SELECT sum(EXTRACT(EPOCH FROM (LEAST(COALESCE(d.ended_at, :dend), :dend) - GREATEST(d.started_at, :start))) / 3600)
                                   FROM downtime d WHERE d.work_order_id = w.id AND d.deleted_at IS NULL AND d.started_at < :dend
                                   AND (d.ended_at IS NULL OR d.ended_at > :start))), 0) AS down_h
                        FROM work_order w JOIN asset a ON a.id = w.asset_id JOIN third_party v ON v.id = w.vendor_id
                        WHERE w.deleted_at IS NULL AND w.status NOT IN ('CANCELLED', 'REJECTED') AND w.created_at >= :start AND w.created_at < :end
                        """ + where + " GROUP BY v.id, v.name ORDER BY count(*) DESC, v.name")
                .params(p)
                .list(r -> levels.put((UUID) r.get(0), new VendorLevel((UUID) r.get(0), r.getString(1), 0, null, ((Number) r.get(2)).intValue(),
                        ((Number) r.get(3)).intValue(), r.getLong(4), r.getLong(5), HealthcareRules.rate(r.getLong(4), r.getLong(5)), r.getLong(6),
                        r.getLong(7), HealthcareRules.rate(r.getLong(6), r.getLong(7)), hours(r.get(8)), hours(r.get(9)),
                        HealthcareRules.round(r.get(10) == null ? 0 : ((Number) r.get(10)).doubleValue()))));
        cs.sql("""
                        SELECT v.id AS vid, v.name AS vname, count(*) AS n, min(k.end_date) AS ends FROM service_contract k JOIN third_party v ON v.id = k.vendor_id
                        WHERE k.deleted_at IS NULL AND k.active AND k.start_date <= :today AND k.end_date >= :today
                          AND EXISTS (SELECT 1 FROM asset a WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                              AND (k.scope -> 'assetIds' @> jsonb_build_array(CAST(a.id AS text))
                                   OR EXISTS (SELECT 1 FROM asset_category c JOIN asset_category up ON c.path <@ up.path
                                              WHERE c.id = a.category_id AND k.scope -> 'categoryIds' @> jsonb_build_array(CAST(up.id AS text))))
                              AND (COALESCE(jsonb_array_length(k.scope -> 'branchIds'), 0) = 0
                                   OR EXISTS (SELECT 1 FROM branch b JOIN branch up ON b.path <@ up.path
                                              WHERE b.id = a.branch_id AND k.scope -> 'branchIds' @> jsonb_build_array(CAST(up.id AS text))))
                        """ + where + ") GROUP BY v.id, v.name ORDER BY v.name")
                .params(contractParams(scopeParams))
                .list(r -> {
                    UUID id = (UUID) r.get(0);
                    VendorLevel l = levels.get(id);
                    int n = ((Number) r.get(2)).intValue();
                    LocalDate ends = date(r.get(3));
                    levels.put(id, l == null
                            ? new VendorLevel(id, r.getString(1), n, ends, 0, 0, 0, 0, null, 0, 0, null, null, null, 0)
                            : new VendorLevel(id, l.vendorName(), n, ends, l.workOrders(), l.open(), l.responseMet(), l.responseMissed(),
                            l.responseRate(), l.resolutionMet(), l.resolutionMissed(), l.resolutionRate(), l.avgResponseHours(),
                            l.avgResolutionHours(), l.downtimeHours()));
                    return null;
                });
        return new VendorLevels(period[0], period[1], List.copyOf(levels.values()));
    }

    /** The vendors query's parameters and today's date, for the contracts in force (those covering a device in scope). */
    private static Map<String, Object> contractParams(Map<String, Object> p) {
        Map<String, Object> q = new HashMap<>(p);
        q.put("today", AppTime.today());
        return q;
    }

    /**
     * {@code GET /healthcare/departments}: the departments of the devices in scope (the Department field's values in use,
     * "Not set" when some have none), with how many devices each, for the filters.
     */
    public List<DepartmentCount> departments(UUID branchId, String sector) {
        if (!features.enabled("UPTIME_BY_DEPARTMENT") && !features.enabled("CALIBRATION")) require("UPTIME_BY_DEPARTMENT", "Departments");
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        Map<String, Integer> counts = new TreeMap<>();
        cs.sql("SELECT a.attributes ->> 'department' AS dept, count(*) AS n FROM asset a WHERE a.deleted_at IS NULL"
                        + " AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')" + where + " GROUP BY 1").params(p)
                .list(r -> counts.merge(HealthcareRules.department(r.getString(0)), ((Number) r.get(1)).intValue(), Integer::sum));
        return counts.entrySet().stream().map(e -> new DepartmentCount(e.getKey(), e.getValue())).toList();
    }

    public record DepartmentCount(String department, int devices) {
    }

    /** {@code GET /healthcare/vendors/work-orders}: a vendor's work orders on the devices over the period, newest first, with their SLA results. */
    public PagedResult<VendorWorkOrder> vendorWorkOrders(UUID vendorId, LocalDate fromIn, LocalDate toIn, UUID branchId, String sector, Pageable pageable) {
        require("VENDOR_SERVICE_LEVELS", "Vendor service levels");
        if (vendorId == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the vendor.", "VENDOR_REQUIRED");
        LocalDate[] period = HealthcareRules.period(fromIn, toIn, AppTime.today());
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        p.put("vendor", vendorId);
        p.put("start", period[0].atStartOfDay(AppTime.ZONE).toOffsetDateTime());
        p.put("end", period[1].plusDays(1).atStartOfDay(AppTime.ZONE).toOffsetDateTime());
        return Pagination.nativePage(cs.sql("""
                        SELECT w.id AS id, w.number AS number, w.type AS type, w.priority AS priority, w.status AS status, a.id AS asset_id,
                               a.code AS asset_code, a.name AS asset_name, a.attributes ->> 'department' AS dept, w.created_at AS created_at,
                               w.response_due_at AS response_due, w.started_at AS started_at, w.completion_due_at AS completion_due,
                               w.completed_at AS completed_at, w.sla_response_met AS r_met, w.sla_resolution_met AS c_met
                        FROM work_order w JOIN asset a ON a.id = w.asset_id
                        WHERE w.deleted_at IS NULL AND w.vendor_id = :vendor AND w.status NOT IN ('CANCELLED', 'REJECTED')
                          AND w.created_at >= :start AND w.created_at < :end
                        """ + where + " ORDER BY w.created_at DESC, w.id").params(p), pageable,
                r -> new VendorWorkOrder((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3), r.getString(4), (UUID) r.get(5),
                        r.getString(6), r.getString(7), HealthcareRules.department(r.getString(8)), offset(r.get(9)), offset(r.get(10)),
                        offset(r.get(11)), offset(r.get(12)), offset(r.get(13)), (Boolean) r.get(14), (Boolean) r.get(15)));
    }

    // ---- helpers

    private void require(String feature, String name) {
        if (!features.enabled(feature)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "This is not part of this organisation's sectors (" + name + ").", "FEATURE_NOT_ENABLED");
        }
    }

    /**
     * The device filter (on {@code a}): the HEALTHCARE sector, the branches in reach (narrowed to a branch and those
     * below), the sectors in reach; a sector chosen in the switcher other than HEALTHCARE leaves nothing.
     */
    private String scope(UUID branchId, String sector, Map<String, Object> p) {
        StringBuilder w = new StringBuilder(" AND a.sector_code = '" + SECTOR + "'");
        BranchScope reach = access.scope();
        List<UUID> within = reach.all() ? null : branches.reachableIds(reach);
        if (branchId != null) {
            String path = branches.getReachable(branchId).getPath();
            List<UUID> subtree = cs.sql("SELECT id FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)")
                    .param("org", CurrentUser.organisationId()).param("path", path).list(r -> (UUID) r.get(0));
            within = within == null ? subtree : subtree.stream().filter(within::contains).toList();
        }
        if (within != null) {
            if (within.isEmpty()) return w.append(" AND false").toString();
            w.append(" AND a.branch_id IN (:branches)");
            p.put("branches", within);
        }
        if (!access.sectorScope().reaches(SECTOR)) w.append(" AND false");
        if (sector != null && !sector.isBlank()) {
            String code = sector.strip().toUpperCase(Locale.ROOT);
            access.requireSector(code);
            if (!SECTOR.equals(code)) w.append(" AND false");
        }
        return w.toString();
    }

    private static Double hours(Object v) {
        return v == null ? null : HealthcareRules.round(((Number) v).doubleValue());
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a == null ? b : b == null ? a : a.isAfter(b) ? a : b;
    }

    static OffsetDateTime offset(Object v) {
        return switch (v) {
            case null -> null;
            case OffsetDateTime o -> o;
            case Instant i -> i.atOffset(ZoneOffset.UTC);
            case Timestamp t -> t.toInstant().atOffset(ZoneOffset.UTC);
            case java.time.ZonedDateTime z -> z.toOffsetDateTime();
            default -> OffsetDateTime.parse(v.toString());
        };
    }

    static LocalDate date(Object v) {
        return switch (v) {
            case null -> null;
            case LocalDate d -> d;
            case java.sql.Date d -> d.toLocalDate();
            default -> LocalDate.parse(v.toString().substring(0, 10));
        };
    }
}
