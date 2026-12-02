package com.pointregister.mining.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.application.MaintenanceInsights;
import com.pointregister.maintenance.application.UptimeRules;
import com.pointregister.mining.domain.MiningComponentFit;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The Mining and Heavy Equipment pack (Phase 9): component life by hours (COMPONENT_LIFE: the major components, the
 * machine each is on and its hours against its expected life; fitting and taking off), the availability report
 * (AVAILABILITY_REPORT: physical availability, use of availability, breakdowns, MTBF and MTTR by category, site or
 * machine) and site transfers (SITE_TRANSFERS: the fleet at each site, and the moves between sites with the engine
 * hours at both ends). Criticality is the shared {@code /criticality}. Each answers 404 FEATURE_NOT_ENABLED to an
 * organisation whose sectors do not include it.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MiningService {
    static final String SECTOR = "MINING";
    private static final int MAX_ROWS = 3000;
    /** The pack's categories of machines with an hour meter, and of major components. */
    private static final String MACHINES = "(SELECT c.id FROM asset_category c JOIN asset_category top ON c.path <@ top.path"
            + " WHERE top.sector_code = 'MINING' AND top.code IN ('HEAVY_MOBILE', 'FIXED_PLANT', 'LIGHT_VEHICLES') AND top.deleted_at IS NULL)";
    private static final String COMPONENTS = "(SELECT c.id FROM asset_category c JOIN asset_category top ON c.path <@ top.path"
            + " WHERE top.sector_code = 'MINING' AND top.code = 'COMPONENTS' AND top.deleted_at IS NULL)";

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final SectorFeatures features;
    private final AssetLedger ledger;
    private final CategoryService categories;
    private final MaintenanceInsights insights;

    public MiningService(CrudService cs, AccessService access, BranchService branches, SectorFeatures features, AssetLedger ledger,
                         CategoryService categories, MaintenanceInsights insights) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.features = features;
        this.ledger = ledger;
        this.categories = categories;
        this.insights = insights;
    }

    // ---- views and requests

    public record ComponentLine(UUID assetId, String code, String name, String category, UUID branchId, String status, BigDecimal hours,
                                BigDecimal lifeHours, Double usedPercent, BigDecimal hoursLeft, MiningRules.LifeState state,
                                UUID fitId, UUID machineId, String machineCode, String machineName, String fleetNumber,
                                OffsetDateTime fittedAt, Double machineHoursPerDay, LocalDate projectedChangeOut, Long fitVersion) {
    }

    public record FitLine(UUID id, UUID machineId, String machineCode, String machineName, OffsetDateTime fittedAt,
                          BigDecimal machineHoursAtFit, BigDecimal componentHoursAtFit, OffsetDateTime removedAt,
                          BigDecimal machineHoursAtRemoval, BigDecimal componentHoursAtRemoval, MiningComponentFit.Reason removalReason,
                          boolean rebuilt, String note, String createdBy, long version) {
    }

    public record ComponentDetail(ComponentLine component, List<FitLine> history) {
    }

    public record FitIn(UUID machineId, BigDecimal componentHours, BigDecimal machineHours, OffsetDateTime fittedAt, String note) {
    }

    public record RemoveIn(Long version, MiningComponentFit.Reason reason, BigDecimal machineHours, Boolean rebuilt, OffsetDateTime removedAt,
                           String note) {
    }

    public record AvailabilityLine(String key, String name, int machines, double scheduledHours, double downHours, double availableHours,
                                   Double operatingHours, Double physicalAvailability, Double utilisation, int breakdowns, Double mtbfHours,
                                   Double mttrHours) {
    }

    public record Availability(LocalDate from, LocalDate to, String groupBy, AvailabilityLine total, List<AvailabilityLine> groups) {
    }

    public record SiteLine(UUID branchId, String branchName, int machines, int available, int down, int outbound, int inbound,
                           Map<String, Integer> byCategory) {
    }

    public record TransferItem(UUID assetId, String code, String name, String fleetNumber, String itemStatus, BigDecimal hoursAtDispatch,
                               BigDecimal hoursAtArrival, BigDecimal hoursInTransit, boolean ranInTransit) {
    }

    public record SiteTransfer(UUID movementId, String number, String status, UUID fromBranchId, String fromBranch, UUID toBranchId,
                               String toBranch, OffsetDateTime dispatchedAt, OffsetDateTime receivedAt, Long daysInTransit, List<TransferItem> items) {
    }

    // ---- component life

    /**
     * {@code GET /mining/components}: the major components in reach, each with its hours (run with its machine's meter
     * while fitted), its expected life and the share used, the machine it is on and the day it is due for change-out at
     * that machine's rate. Most used first.
     */
    public List<ComponentLine> components(UUID branchId, String sector, MiningRules.LifeState state, UUID machineId) {
        require("COMPONENT_LIFE", "Component life");
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        if (machineId != null) {
            ledger.reachable(machineId);
            where += " AND f.machine_id = :machine";
            p.put("machine", machineId);
        }
        List<ComponentLine> out = componentLines(" AND a.category_id IN " + COMPONENTS + where, p);
        return out.stream().filter(c -> state == null || c.state() == state)
                .sorted(Comparator.comparing((ComponentLine c) -> c.usedPercent() == null ? -1.0 : c.usedPercent()).reversed()
                        .thenComparing(ComponentLine::code, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** {@code GET /mining/components/{id}}: a component and every fit it has had, latest first. */
    public ComponentDetail component(UUID id) {
        require("COMPONENT_LIFE", "Component life");
        AssetLedger.AssetRef a = componentRef(id);
        Map<String, Object> p = new HashMap<>();
        p.put("id", a.id());
        ComponentLine line = componentLines(" AND a.id = :id", p).stream().findFirst()
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Asset not found", "ASSET_NOT_FOUND"));
        return new ComponentDetail(line, history(a.id()));
    }

    /** {@code GET /mining/machines/{id}/components}: the components on a machine now. */
    public List<ComponentLine> machineComponents(UUID machineId) {
        require("COMPONENT_LIFE", "Component life");
        AssetLedger.AssetRef m = ledger.reachable(machineId);
        Map<String, Object> p = new HashMap<>();
        p.put("machine", m.id());
        return componentLines(" AND f.machine_id = :machine", p);
    }

    /**
     * {@code POST /mining/components/{id}/fit}: the component goes onto a machine. Its hours (default: what it has now)
     * and the machine's meter (default: its last reading) at that moment. 400 {@code NOT_A_COMPONENT},
     * {@code NOT_A_MACHINE}, {@code MACHINE_HOURS_REQUIRED}, {@code HOURS_INVALID}, {@code DATE_IN_FUTURE}; 404; 409
     * {@code COMPONENT_FITTED}, {@code ASSET_DISPOSED}.
     */
    @Transactional
    public ComponentDetail fit(UUID id, FitIn in) {
        require("COMPONENT_LIFE", "Component life");
        AssetLedger.AssetRef c = componentRef(id);
        if (in == null || in.machineId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the machine.", "MACHINE_REQUIRED");
        AssetLedger.AssetRef m = ledger.reachable(in.machineId());
        if (!hasField(m, MiningRules.ENGINE_HOURS) || m.id().equals(c.id())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a machine with an hour meter.", "NOT_A_MACHINE");
        }
        for (AssetLedger.AssetRef a : List.of(c, m)) {
            if (a.status() == Asset.Status.DISPOSED || a.status() == Asset.Status.TRANSFERRED_OUT) {
                throw new ApiError(HttpStatus.CONFLICT, "This asset has left the register.", "ASSET_DISPOSED");
            }
        }
        if (openFit(c.id()) != null) {
            throw new ApiError(HttpStatus.CONFLICT, "This component is on a machine: take it off first.", "COMPONENT_FITTED");
        }
        OffsetDateTime at = in.fittedAt() == null ? AppTime.now() : in.fittedAt();
        if (at.isAfter(AppTime.now().plusMinutes(5))) throw new ApiError(HttpStatus.BAD_REQUEST, "Not in the future.", "DATE_IN_FUTURE");
        BigDecimal machineHours = MiningRules.hours(in.machineHours() != null ? in.machineHours() : latestReading(m.id()));
        if (machineHours == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The machine has no hour reading: give its hours now.", "MACHINE_HOURS_REQUIRED");
        }
        BigDecimal componentHours = MiningRules.hours(in.componentHours() != null ? in.componentHours() : restingHours(c.id()));
        MiningComponentFit f = new MiningComponentFit();
        f.setId(JavaUtils.genId());
        f.setOrganisationId(CurrentUser.organisationId());
        f.setComponentId(c.id());
        f.setMachineId(m.id());
        f.setFittedAt(at);
        f.setMachineHoursAtFit(machineHours);
        f.setComponentHoursAtFit(componentHours == null ? BigDecimal.ZERO : componentHours);
        f.setNote(MiningRules.text(in.note(), 1000, "TEXT_TOO_LONG"));
        cs.save(f);
        cs.flush();
        return component(c.id());
    }

    /**
     * {@code POST /mining/components/{id}/remove}: the component comes off its machine, with its hours then (from the
     * machine's meter, default: its last reading) and why; rebuilt, it starts again from zero. 400
     * {@code REASON_REQUIRED}, {@code HOURS_INVALID}; 409 {@code COMPONENT_NOT_FITTED}, {@code VERSION_CONFLICT}.
     */
    @Transactional
    public ComponentDetail remove(UUID id, RemoveIn in) {
        require("COMPONENT_LIFE", "Component life");
        AssetLedger.AssetRef c = componentRef(id);
        MiningComponentFit f = openFit(c.id());
        if (f == null) throw new ApiError(HttpStatus.CONFLICT, "This component is not on a machine.", "COMPONENT_NOT_FITTED");
        if (in == null || in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(f, LockModeType.PESSIMISTIC_WRITE);
        if (in.version() != f.getVersion()) throw new ApiError(HttpStatus.CONFLICT, "Changed by someone else. Reload it.", "VERSION_CONFLICT");
        if (in.reason() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why it came off.", "REASON_REQUIRED");
        OffsetDateTime at = in.removedAt() == null ? AppTime.now() : in.removedAt();
        if (at.isAfter(AppTime.now().plusMinutes(5)) || at.isBefore(f.getFittedAt())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Between the fitting and now.", "DATES_INVALID");
        }
        BigDecimal machineHours = MiningRules.hours(in.machineHours() != null ? in.machineHours() : latestReading(f.getMachineId()));
        if (machineHours == null) machineHours = f.getMachineHoursAtFit();
        f.setRemovedAt(at);
        f.setMachineHoursAtRemoval(machineHours);
        f.setComponentHoursAtRemoval(MiningRules.fittedHours(f.getComponentHoursAtFit(), f.getMachineHoursAtFit(), machineHours));
        f.setRemovalReason(in.reason());
        f.setRebuilt(Boolean.TRUE.equals(in.rebuilt()) || in.reason() == MiningComponentFit.Reason.REBUILD);
        if (in.note() != null) f.setNote(MiningRules.text(in.note(), 1000, "TEXT_TOO_LONG"));
        cs.save(f);
        cs.flush();
        return component(c.id());
    }

    // ---- the availability report

    /**
     * {@code GET /mining/availability}: the machines with an hour meter over a period (a month back by default), by
     * category, site or machine: scheduled hours (their operating hours), downtime, hours available, hours run (their
     * meter), physical availability, use of availability, breakdowns, MTBF and MTTR; and the whole fleet's.
     */
    public Availability availability(LocalDate fromIn, LocalDate toIn, UUID branchId, String sector, String groupByIn) {
        require("AVAILABILITY_REPORT", "Availability report");
        String groupBy = groupByIn == null || groupByIn.isBlank() ? "CATEGORY" : groupByIn.strip().toUpperCase(Locale.ROOT);
        if (!Set.of("CATEGORY", "BRANCH", "MACHINE").contains(groupBy)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Group by CATEGORY, BRANCH or MACHINE.", "GROUP_BY_INVALID");
        }
        LocalDate[] period = MiningRules.period(fromIn, toIn, AppTime.today());
        OffsetDateTime from = period[0].atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime end = period[1].plusDays(1).atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime now = AppTime.now();
        OffsetDateTime to = end.isAfter(now) ? now : end;
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, p);
        p.put("start", from);
        p.put("end", end);
        p.put("field", MiningRules.ENGINE_HOURS);
        record Machine(UUID id, String code, String name, UUID category, String categoryName, UUID branch, String branchName, int breakdowns,
                       BigDecimal before, BigDecimal firstIn, BigDecimal lastIn) {
        }
        List<Machine> machines = cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.name AS name, a.category_id AS category, c.name AS category_name, a.branch_id AS branch,
                               b.name AS branch_name,
                               (SELECT count(*) FROM work_order w WHERE w.asset_id = a.id AND w.deleted_at IS NULL AND w.type IN ('CORRECTIVE', 'EMERGENCY')
                                    AND w.status NOT IN ('CANCELLED', 'REJECTED') AND w.created_at >= :start AND w.created_at < :end) AS breakdowns,
                               (SELECT m.value FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field AND m.deleted_at IS NULL
                                    AND m.read_at < :start ORDER BY m.read_at DESC LIMIT 1) AS before_value,
                               (SELECT m.value FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field AND m.deleted_at IS NULL
                                    AND m.read_at >= :start AND m.read_at < :end ORDER BY m.read_at LIMIT 1) AS first_value,
                               (SELECT m.value FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field AND m.deleted_at IS NULL
                                    AND m.read_at >= :start AND m.read_at < :end ORDER BY m.read_at DESC LIMIT 1) AS last_value
                        FROM asset a JOIN asset_category c ON c.id = a.category_id JOIN branch b ON b.id = a.branch_id
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND a.category_id IN\s""" + MACHINES + where
                        + " ORDER BY a.code LIMIT " + MAX_ROWS)
                .params(p)
                .list(r -> new Machine((UUID) r.get(0), r.getString(1), r.getString(2), (UUID) r.get(3), r.getString(4), (UUID) r.get(5),
                        r.getString(6), ((Number) r.get(7)).intValue(), (BigDecimal) r.get(8), (BigDecimal) r.get(9), (BigDecimal) r.get(10)));
        Map<UUID, List<UptimeRules.Down>> downs = downtime(machines.stream().map(Machine::id).toList(), from, to);
        Map<UUID, UptimeRules.Schedule> schedules = new HashMap<>();
        Map<String, double[]> groups = new LinkedHashMap<>();
        Map<String, String> names = new HashMap<>();
        double[] total = new double[8];
        for (Machine m : machines) {
            List<UptimeRules.Down> mine = downs.getOrDefault(m.id(), List.of());
            UptimeRules.Uptime u = to.isAfter(from)
                    ? UptimeRules.uptime(schedules.computeIfAbsent(m.category(), insights::scheduleOf), mine, from, to, AppTime.ZONE)
                    : new UptimeRules.Uptime(0, 0, null);
            BigDecimal base = m.before() != null ? m.before() : m.firstIn();
            double run = base == null || m.lastIn() == null ? -1 : Math.max(0, m.lastIn().subtract(base).doubleValue());
            String key = switch (groupBy) {
                case "BRANCH" -> m.branch().toString();
                case "MACHINE" -> m.id().toString();
                default -> m.category().toString();
            };
            names.putIfAbsent(key, switch (groupBy) {
                case "BRANCH" -> m.branchName();
                case "MACHINE" -> m.code() + " " + m.name();
                default -> m.categoryName();
            });
            for (double[] t : List.of(groups.computeIfAbsent(key, k -> new double[8]), total)) {
                t[0]++;
                t[1] += u.scheduledHours();
                t[2] += u.downHours();
                if (run >= 0) {
                    t[3] += run;
                    t[4]++;
                }
                t[5] += m.breakdowns();
                t[6] += mine.size();
            }
        }
        List<AvailabilityLine> lines = new ArrayList<>();
        groups.forEach((k, t) -> lines.add(line(k, names.get(k), t)));
        lines.sort(Comparator.comparing((AvailabilityLine l) -> l.physicalAvailability() == null ? 101.0 : l.physicalAvailability())
                .thenComparing(AvailabilityLine::name, Comparator.nullsLast(Comparator.naturalOrder())));
        return new Availability(period[0], period[1], groupBy, line("TOTAL", "All machines", total), lines);
    }

    private static AvailabilityLine line(String key, String name, double[] t) {
        double available = Math.max(0, t[1] - t[2]);
        Double run = t[4] > 0 ? MiningRules.round(t[3]) : null;
        return new AvailabilityLine(key, name, (int) t[0], MiningRules.round(t[1]), MiningRules.round(t[2]), MiningRules.round(available), run,
                MiningRules.availability(t[1], t[2]), MiningRules.utilisation(run, available), (int) t[5], MiningRules.mtbf(t[1], t[2], (int) t[5]),
                MiningRules.mttr(t[2], (int) t[6]));
    }

    // ---- site transfers

    /**
     * {@code GET /mining/sites}: each site (branch) in reach with its machines: how many, available, down, on their way
     * out and on their way in, and how many of each category.
     */
    public List<SiteLine> sites(String sector) {
        require("SITE_TRANSFERS", "Site transfers");
        Map<String, Object> p = new HashMap<>();
        String where = scope(null, sector, p);
        Map<UUID, Object[]> sites = new LinkedHashMap<>();
        cs.sql("""
                        SELECT b.id AS branch, b.name AS branch_name, c.name AS category, count(*) AS n,
                               count(*) FILTER (WHERE a.status IN ('IN_USE', 'IN_STORE')) AS available,
                               count(*) FILTER (WHERE a.status = 'UNDER_REPAIR') AS down
                        FROM asset a JOIN branch b ON b.id = a.branch_id JOIN asset_category c ON c.id = a.category_id
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND a.category_id IN\s""" + MACHINES + where
                        + " GROUP BY b.id, b.name, c.name ORDER BY b.name, c.name")
                .params(p)
                .list(r -> {
                    Object[] s = sites.computeIfAbsent((UUID) r.get(0), k -> new Object[]{r.getString(1), new int[5], new TreeMap<String, Integer>()});
                    int[] n = (int[]) s[1];
                    n[0] += ((Number) r.get(3)).intValue();
                    n[1] += ((Number) r.get(4)).intValue();
                    n[2] += ((Number) r.get(5)).intValue();
                    @SuppressWarnings("unchecked") Map<String, Integer> byCat = (Map<String, Integer>) s[2];
                    byCat.merge(r.getString(2), ((Number) r.get(3)).intValue(), Integer::sum);
                    return null;
                });
        // the machines on the road: out of their site, and coming in to another
        cs.sql("""
                        SELECT mv.from_branch_id AS from_b, mv.to_branch_id AS to_b, count(*) AS n
                        FROM movement mv JOIN movement_item i ON i.movement_id = mv.id JOIN asset a ON a.id = i.asset_id
                        WHERE mv.deleted_at IS NULL AND mv.status = 'IN_TRANSIT' AND mv.type = 'BRANCH_TO_BRANCH' AND i.status = 'DISPATCHED'
                          AND a.category_id IN\s""" + MACHINES + where + " GROUP BY mv.from_branch_id, mv.to_branch_id")
                .params(p)
                .list(r -> {
                    int n = ((Number) r.get(2)).intValue();
                    Object[] out = sites.get((UUID) r.get(0));
                    if (out != null) ((int[]) out[1])[3] += n;
                    Object[] in = r.get(1) == null ? null : sites.get((UUID) r.get(1));
                    if (in != null) ((int[]) in[1])[4] += n;
                    return null;
                });
        List<SiteLine> out = new ArrayList<>();
        sites.forEach((id, s) -> {
            int[] n = (int[]) s[1];
            @SuppressWarnings("unchecked") Map<String, Integer> byCat = (Map<String, Integer>) s[2];
            out.add(new SiteLine(id, (String) s[0], n[0], n[1], n[2], n[3], n[4], byCat));
        });
        return out;
    }

    /**
     * {@code GET /mining/site-transfers}: the moves between sites that carry the pack's machines, newest first: from,
     * to, when dispatched and received, days on the road, and each machine's engine hours at dispatch and at arrival
     * (a machine that ran on the way was driven, not carried).
     */
    public PagedResult<SiteTransfer> siteTransfers(String status, UUID branchId, String sector, Pageable pageable) {
        require("SITE_TRANSFERS", "Site transfers");
        Map<String, Object> p = new HashMap<>();
        String where = scope(null, sector, p);
        StringBuilder w = new StringBuilder();
        if (status != null && !status.isBlank()) {
            w.append(" AND mv.status = :status");
            p.put("status", status.strip().toUpperCase(Locale.ROOT));
        }
        List<UUID> reach = reachIds(branchId);
        if (reach != null) {
            if (reach.isEmpty()) w.append(" AND false");
            else {
                w.append(" AND (mv.from_branch_id IN (:sites) OR mv.to_branch_id IN (:sites))");
                p.put("sites", reach);
            }
        }
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql("""
                        SELECT mv.id AS id FROM movement mv WHERE mv.deleted_at IS NULL AND mv.type = 'BRANCH_TO_BRANCH'
                          AND EXISTS (SELECT 1 FROM movement_item i JOIN asset a ON a.id = i.asset_id WHERE i.movement_id = mv.id
                                      AND a.category_id IN\s""" + MACHINES + where + ")" + w + " ORDER BY mv.created_at DESC, mv.id").params(p),
                pageable, r -> (UUID) r.get(0));
        if (ids.pageResult().isEmpty()) return Pagination.withContent(ids, List.of());
        Map<UUID, List<TransferItem>> items = new HashMap<>();
        cs.sql("""
                        SELECT i.movement_id AS mv, a.id AS asset, a.code AS code, a.name AS name, a.attributes ->> 'fleet_number' AS fleet, i.status AS st,
                               (SELECT m.value FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field AND m.deleted_at IS NULL
                                    AND mv.dispatched_at IS NOT NULL AND m.read_at <= mv.dispatched_at ORDER BY m.read_at DESC LIMIT 1) AS at_dispatch,
                               (SELECT m.value FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field AND m.deleted_at IS NULL
                                    AND mv.received_at IS NOT NULL AND m.read_at >= mv.received_at ORDER BY m.read_at LIMIT 1) AS at_arrival
                        FROM movement_item i JOIN movement mv ON mv.id = i.movement_id JOIN asset a ON a.id = i.asset_id
                        WHERE i.movement_id IN (:ids) AND a.category_id IN\s""" + MACHINES + " ORDER BY a.code")
                .param("ids", ids.pageResult()).param("field", MiningRules.ENGINE_HOURS)
                .list(r -> {
                    BigDecimal d = (BigDecimal) r.get(6);
                    BigDecimal a = (BigDecimal) r.get(7);
                    BigDecimal ran = d == null || a == null ? null : a.subtract(d).max(BigDecimal.ZERO);
                    return items.computeIfAbsent((UUID) r.get(0), k -> new ArrayList<>()).add(new TransferItem((UUID) r.get(1), r.getString(2),
                            r.getString(3), r.getString(4), r.getString(5), d, a, ran, ran != null && ran.compareTo(BigDecimal.ONE) > 0));
                });
        Map<UUID, SiteTransfer> byId = new HashMap<>();
        cs.sql("""
                        SELECT mv.id AS id, mv.number AS number, mv.status AS status, mv.from_branch_id AS from_id, fb.name AS from_name,
                               mv.to_branch_id AS to_id, tb.name AS to_name, mv.dispatched_at AS dispatched, mv.received_at AS received
                        FROM movement mv JOIN branch fb ON fb.id = mv.from_branch_id LEFT JOIN branch tb ON tb.id = mv.to_branch_id
                        WHERE mv.id IN (:ids)""")
                .param("ids", ids.pageResult())
                .list(r -> {
                    OffsetDateTime sent = offset(r.get(7));
                    OffsetDateTime got = offset(r.get(8));
                    Long days = sent == null ? null : ChronoUnit.DAYS.between(sent, got == null ? AppTime.now() : got);
                    return byId.put((UUID) r.get(0), new SiteTransfer((UUID) r.get(0), r.getString(1), r.getString(2), (UUID) r.get(3), r.getString(4),
                            (UUID) r.get(5), r.getString(6), sent, got, days, items.getOrDefault((UUID) r.get(0), List.of())));
                });
        return Pagination.withContent(ids, ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList());
    }

    // ---- helpers

    private List<ComponentLine> componentLines(String where, Map<String, Object> p) {
        p.put("field", MiningRules.ENGINE_HOURS);
        p.put("since", AppTime.now().minusDays(30));
        LocalDate today = AppTime.today();
        return cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.name AS name, c.name AS category, a.branch_id AS branch, a.status AS status,
                               a.attributes ->> 'component_life_hours' AS life, a.attributes ->> 'component_hours' AS hours_field,
                               f.id AS fit_id, f.machine_id AS machine_id, m.code AS machine_code, m.name AS machine_name,
                               m.attributes ->> 'fleet_number' AS fleet, f.fitted_at AS fitted_at, f.machine_hours_at_fit AS m_at_fit,
                               f.component_hours_at_fit AS c_at_fit, f.version AS fit_version,
                               lr.value AS m_now, lr.read_at AS m_now_at, fr.value AS m_first, fr.read_at AS m_first_at,
                               lf.component_hours_at_removal AS last_off, lf.rebuilt AS last_rebuilt
                        FROM asset a JOIN asset_category c ON c.id = a.category_id
                        LEFT JOIN mining_component_fit f ON f.component_id = a.id AND f.removed_at IS NULL AND f.deleted_at IS NULL
                        LEFT JOIN asset m ON m.id = f.machine_id
                        LEFT JOIN LATERAL (SELECT x.value, x.read_at FROM meter_reading x WHERE x.asset_id = f.machine_id AND x.field_key = :field
                             AND x.deleted_at IS NULL ORDER BY x.read_at DESC LIMIT 1) lr ON true
                        LEFT JOIN LATERAL (SELECT x.value, x.read_at FROM meter_reading x WHERE x.asset_id = f.machine_id AND x.field_key = :field
                             AND x.deleted_at IS NULL AND x.read_at >= :since ORDER BY x.read_at LIMIT 1) fr ON true
                        LEFT JOIN LATERAL (SELECT y.component_hours_at_removal, y.rebuilt FROM mining_component_fit y WHERE y.component_id = a.id
                             AND y.removed_at IS NOT NULL AND y.deleted_at IS NULL ORDER BY y.removed_at DESC LIMIT 1) lf ON true
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                        """ + where + " ORDER BY a.code LIMIT " + MAX_ROWS)
                .params(p)
                .list(r -> {
                    BigDecimal life = number(r.getString(6));
                    BigDecimal hours;
                    if (r.get(8) != null) {
                        hours = MiningRules.fittedHours((BigDecimal) r.get(15), (BigDecimal) r.get(14), (BigDecimal) r.get(17));
                    } else if (r.get(22) != null) {
                        // off a machine: as it came off (zero once rebuilt)
                        hours = Boolean.TRUE.equals(r.get(22)) ? BigDecimal.ZERO : (BigDecimal) r.get(21);
                    } else {
                        hours = Optional.ofNullable(number(r.getString(7))).orElse(BigDecimal.ZERO);
                    }
                    Double rate = r.get(8) == null ? null
                            : MiningRules.perDay((BigDecimal) r.get(19), offset(r.get(20)), (BigDecimal) r.get(17), offset(r.get(18)));
                    BigDecimal left = life == null ? null : life.subtract(hours);
                    return new ComponentLine((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3), (UUID) r.get(4), r.getString(5),
                            hours, life, MiningRules.used(hours, life), left, MiningRules.life(hours, life), (UUID) r.get(8), (UUID) r.get(9),
                            r.getString(10), r.getString(11), r.getString(12), offset(r.get(13)), rate,
                            r.get(8) == null ? null : MiningRules.projected(left, rate, today), r.get(16) == null ? null : ((Number) r.get(16)).longValue());
                });
    }

    private List<FitLine> history(UUID component) {
        return cs.sql("""
                        SELECT f.id AS id, f.machine_id AS machine_id, m.code AS code, m.name AS name, f.fitted_at AS fitted_at,
                               f.machine_hours_at_fit AS m_fit, f.component_hours_at_fit AS c_fit, f.removed_at AS removed_at,
                               f.machine_hours_at_removal AS m_off, f.component_hours_at_removal AS c_off, f.removal_reason AS reason, f.rebuilt AS rebuilt,
                               f.note AS note, f.created_by AS created_by, f.version AS version
                        FROM mining_component_fit f JOIN asset m ON m.id = f.machine_id
                        WHERE f.component_id = :component AND f.deleted_at IS NULL ORDER BY f.fitted_at DESC""")
                .param("component", component)
                .list(r -> new FitLine((UUID) r.get(0), (UUID) r.get(1), r.getString(2), r.getString(3), offset(r.get(4)), (BigDecimal) r.get(5),
                        (BigDecimal) r.get(6), offset(r.get(7)), (BigDecimal) r.get(8), (BigDecimal) r.get(9),
                        r.get(10) == null ? null : MiningComponentFit.Reason.valueOf(r.getString(10)), Boolean.TRUE.equals(r.get(11)), r.getString(12),
                        r.getString(13), ((Number) r.get(14)).longValue()));
    }

    /** The component in reach (404), one of the pack's major components (400 {@code NOT_A_COMPONENT}). */
    private AssetLedger.AssetRef componentRef(UUID id) {
        AssetLedger.AssetRef c = ledger.reachable(id);
        if (!hasField(c, "component_life_hours")) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This is not a major component (engine, transmission, final drive).", "NOT_A_COMPONENT");
        }
        return c;
    }

    private boolean hasField(AssetLedger.AssetRef a, String key) {
        return categories.fields(a.sectorCode(), a.categoryId()).stream().anyMatch(f -> key.equals(f.key()));
    }

    private MiningComponentFit openFit(UUID component) {
        return MiningComponentFit.query(cs.getEm()).where(MiningComponentFit._componentId, component).andWhereIsNull(MiningComponentFit._removedAt)
                .andWhereIsNull(MiningComponentFit._deletedAt).execute();
    }

    /** A component's hours off a machine: as it came off its last machine (zero if rebuilt), else its Component hours field. */
    private BigDecimal restingHours(UUID component) {
        MiningComponentFit last = MiningComponentFit.query(cs.getEm()).where(MiningComponentFit._componentId, component)
                .andWhereIsNull(MiningComponentFit._deletedAt).orderByDesc(MiningComponentFit._fittedAt).limit(1).execute();
        if (last != null && last.getRemovedAt() != null) return last.isRebuilt() ? BigDecimal.ZERO : last.getComponentHoursAtRemoval();
        String field = cs.sql("SELECT attributes ->> 'component_hours' FROM asset WHERE id = :id").param("id", component).scalar(String.class);
        return Optional.ofNullable(number(field)).orElse(BigDecimal.ZERO);
    }

    private BigDecimal latestReading(UUID asset) {
        return cs.sql("SELECT value FROM meter_reading WHERE asset_id = :a AND field_key = :f AND deleted_at IS NULL ORDER BY read_at DESC LIMIT 1")
                .param("a", asset).param("f", MiningRules.ENGINE_HOURS).list(r -> (BigDecimal) r.get(0)).stream().findFirst().orElse(null);
    }

    private void require(String feature, String name) {
        if (!features.enabled(feature)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "This is not part of this organisation's sectors (" + name + ").", "FEATURE_NOT_ENABLED");
        }
    }

    /** The branches in reach, narrowed to a branch and those below it; null for every branch. */
    private List<UUID> reachIds(UUID branchId) {
        BranchScope reach = access.scope();
        List<UUID> within = reach.all() ? null : branches.reachableIds(reach);
        if (branchId == null) return within;
        String path = branches.getReachable(branchId).getPath();
        List<UUID> subtree = cs.sql("SELECT id FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)")
                .param("org", CurrentUser.organisationId()).param("path", path).list(r -> (UUID) r.get(0));
        return within == null ? subtree : subtree.stream().filter(within::contains).toList();
    }

    /** The asset filter (on {@code a}): the MINING sector, the branches in reach (narrowed to a branch), the sector reach and switcher. */
    private String scope(UUID branchId, String sector, Map<String, Object> p) {
        StringBuilder w = new StringBuilder(" AND a.sector_code = '" + SECTOR + "'");
        List<UUID> within = reachIds(branchId);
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

    private Map<UUID, List<UptimeRules.Down>> downtime(List<UUID> assets, OffsetDateTime from, OffsetDateTime to) {
        Map<UUID, List<UptimeRules.Down>> downs = new HashMap<>();
        if (assets.isEmpty() || !to.isAfter(from)) return downs;
        cs.sql("SELECT d.asset_id AS asset, d.started_at AS started, d.ended_at AS ended FROM downtime d WHERE d.deleted_at IS NULL"
                        + " AND d.asset_id IN (:assets) AND d.started_at < :to AND (d.ended_at IS NULL OR d.ended_at > :from)")
                .param("assets", assets).param("from", from).param("to", to)
                .list(r -> downs.computeIfAbsent((UUID) r.get(0), k -> new ArrayList<>()).add(new UptimeRules.Down(offset(r.get(1)), offset(r.get(2)))));
        return downs;
    }

    private static BigDecimal number(String v) {
        if (v == null || v.isBlank()) return null;
        try {
            return new BigDecimal(v.strip());
        } catch (NumberFormatException e) {
            return null;
        }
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
}
