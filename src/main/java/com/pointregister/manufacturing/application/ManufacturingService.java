package com.pointregister.manufacturing.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.application.MaintenanceInsights;
import com.pointregister.maintenance.application.MeterReadingService;
import com.pointregister.maintenance.application.PartsService;
import com.pointregister.maintenance.application.UptimeRules;
import com.pointregister.maintenance.domain.MeterReading;
import com.pointregister.manufacturing.domain.MachinePart;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * The Manufacturing pack (Phase 9): machines by criticality (CRITICALITY, shared with Mining), cycle-based maintenance
 * (CYCLE_MAINTENANCE: the counters, their rate and the plans they drive, and a shift's counter readings in one go) and
 * parts by machine (PARTS_BY_MACHINE: each machine's parts list with stock and use, and the machines a part is on).
 * Each answers 404 FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ManufacturingService {
    private static final int MAX_MACHINES = 3000;
    private static final String OPEN = "('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')";
    private static final List<String> CLASSES = List.of("A", "B", "C", ManufacturingRules.NOT_SET);

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final SectorFeatures features;
    private final AssetLedger ledger;
    private final MaintenanceInsights insights;
    private final MeterReadingService meters;
    private final PartsService parts;
    private final com.pointregister.catalogue.application.CategoryService categories;
    private final TransactionTemplate readTx;

    public ManufacturingService(CrudService cs, AccessService access, BranchService branches, SectorFeatures features, AssetLedger ledger,
                                MaintenanceInsights insights, MeterReadingService meters, PartsService parts,
                                com.pointregister.catalogue.application.CategoryService categories, PlatformTransactionManager transactions) {
        this.categories = categories;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.features = features;
        this.ledger = ledger;
        this.insights = insights;
        this.meters = meters;
        this.parts = parts;
        this.readTx = new TransactionTemplate(transactions);
        this.readTx.setReadOnly(true);
    }

    // ---- views and requests

    public record ClassLine(String criticality, int machines, int downNow, int openWorkOrders, int overduePreventive, int breakdowns,
                            double scheduledHours, double downHours, Double availability, Double mtbfHours, Double mttrHours) {
    }

    public record Attention(UUID assetId, String code, String name, String criticality, String status, boolean down, int overduePreventive,
                            int openWorkOrders) {
    }

    public record Criticality(LocalDate from, LocalDate to, int machines, List<ClassLine> classes, List<Attention> attention) {
    }

    public record PlanLine(UUID planId, String name, BigDecimal interval, BigDecimal nextDueAt, BigDecimal cyclesLeft, LocalDate projectedDue,
                           UUID openWorkOrderId, String openWorkOrderNumber) {
    }

    public record CycleMachine(UUID assetId, String code, String name, String productionLine, String criticality, BigDecimal lastReading,
                               OffsetDateTime lastReadAt, Double cyclesPerDay, List<PlanLine> plans) {
    }

    public record CycleIn(UUID assetId, BigDecimal value, OffsetDateTime readAt) {
    }

    public record CycleEntry(List<CycleIn> readings) {
    }

    public record CycleResult(UUID assetId, boolean saved, int workOrdersCreated, String error, String message) {
    }

    public record CycleEntered(int saved, int refused, int workOrdersCreated, List<CycleResult> results) {
    }

    public record MachinePartIn(Long version, UUID partId, BigDecimal quantity, String position, String note) {
    }

    public record MachinePartLine(UUID id, UUID partId, String partNumber, String partName, String unit, BigDecimal quantity, String position,
                                  String note, BigDecimal onHand, boolean belowMinimum, BigDecimal issued12Months,
                                  OffsetDateTime lastIssuedAt, long version) {
    }

    public record CompatiblePart(UUID partId, String partNumber, String partName, String unit, BigDecimal onHand, boolean belowMinimum) {
    }

    public record MachineParts(UUID assetId, String code, String name, List<MachinePartLine> lines, List<CompatiblePart> compatible) {
    }

    public record PartMachine(UUID lineId, UUID assetId, String code, String name, UUID branchId, BigDecimal quantity, String position) {
    }

    // ---- criticality

    /**
     * {@code GET /criticality}: the machines of the sectors with criticality (Manufacturing, Mining), those whose category
     * has the Criticality field (not tooling, components or instruments), by class A, B, C
     * (and those not set) over a period (a month back by default): how many, down now, open work orders, overdue planned
     * work, breakdowns, availability, MTBF and MTTR; and the A machines that need attention (down, or planned work overdue).
     */
    public Criticality criticality(LocalDate fromIn, LocalDate toIn, UUID branchId, String sector) {
        require("CRITICALITY", "Criticality");
        LocalDate[] period = ManufacturingRules.period(fromIn, toIn, AppTime.today());
        OffsetDateTime from = period[0].atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime end = period[1].plusDays(1).atStartOfDay(AppTime.ZONE).toOffsetDateTime();
        OffsetDateTime now = AppTime.now();
        OffsetDateTime to = end.isAfter(now) ? now : end;
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, sectorsWith("CRITICALITY"), p);
        p.put("today", AppTime.today());
        p.put("start", from);
        p.put("end", end);
        record Machine(UUID id, String code, String name, UUID category, String criticality, String status, int open, int overdue, int breakdowns) {
        }
        List<Machine> machines = cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.name AS name, a.category_id AS category, a.attributes ->> 'criticality' AS crit,
                               a.status AS status,
                               (SELECT count(*) FROM work_order w WHERE w.asset_id = a.id AND w.deleted_at IS NULL AND w.status IN\s""" + OPEN + """
                ) AS open_n,
                               (SELECT count(*) FROM work_order w WHERE w.asset_id = a.id AND w.deleted_at IS NULL AND w.status IN\s""" + OPEN + """
                                    AND w.type IN ('PREVENTIVE', 'INSPECTION', 'CALIBRATION') AND w.due_date < :today) AS overdue_n,
                               (SELECT count(*) FROM work_order w WHERE w.asset_id = a.id AND w.deleted_at IS NULL
                                    AND w.type IN ('CORRECTIVE', 'EMERGENCY') AND w.status NOT IN ('CANCELLED', 'REJECTED')
                                    AND w.created_at >= :start AND w.created_at < :end) AS breakdowns
                        FROM asset a WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                          AND EXISTS (SELECT 1 FROM category_field cf JOIN field_definition fd ON fd.id = cf.field_id
                                      JOIN asset_category up ON up.id = cf.category_id JOIN asset_category me ON me.id = a.category_id
                                      WHERE fd.field_key = 'criticality' AND me.path <@ up.path AND cf.deleted_at IS NULL AND fd.deleted_at IS NULL)
                        """ + where + " ORDER BY a.code LIMIT " + MAX_MACHINES)
                .params(p)
                .list(r -> new Machine((UUID) r.get(0), r.getString(1), r.getString(2), (UUID) r.get(3), ManufacturingRules.criticality(r.getString(4)),
                        r.getString(5), ((Number) r.get(6)).intValue(), ((Number) r.get(7)).intValue(), ((Number) r.get(8)).intValue()));
        Map<UUID, List<UptimeRules.Down>> downs = downtime(machines.stream().map(Machine::id).toList(), from, to);
        Map<UUID, UptimeRules.Schedule> schedules = new HashMap<>();
        Map<String, double[]> byClass = new LinkedHashMap<>();
        CLASSES.forEach(c -> byClass.put(c, new double[8]));
        List<Attention> attention = new ArrayList<>();
        for (Machine m : machines) {
            List<UptimeRules.Down> mine = downs.getOrDefault(m.id(), List.of());
            UptimeRules.Uptime u = to.isAfter(from)
                    ? UptimeRules.uptime(schedules.computeIfAbsent(m.category(), insights::scheduleOf), mine, from, to, AppTime.ZONE)
                    : new UptimeRules.Uptime(0, 0, null);
            boolean down = "UNDER_REPAIR".equals(m.status());
            double[] t = byClass.get(m.criticality());
            t[0]++;
            if (down) t[1]++;
            t[2] += m.open();
            t[3] += m.overdue();
            t[4] += m.breakdowns();
            t[5] += u.scheduledHours();
            t[6] += u.downHours();
            t[7] += mine.size();
            if ("A".equals(m.criticality()) && (down || m.overdue() > 0)) {
                attention.add(new Attention(m.id(), m.code(), m.name(), m.criticality(), m.status(), down, m.overdue(), m.open()));
            }
        }
        List<ClassLine> classes = new ArrayList<>();
        byClass.forEach((k, t) -> {
            if (t[0] == 0 && ManufacturingRules.NOT_SET.equals(k)) return;
            classes.add(new ClassLine(k, (int) t[0], (int) t[1], (int) t[2], (int) t[3], (int) t[4], ManufacturingRules.round(t[5]),
                    ManufacturingRules.round(t[6]), ManufacturingRules.availability(t[5], t[6]), ManufacturingRules.mtbf(t[5], t[6], (int) t[4]),
                    ManufacturingRules.mttr(t[6], (int) t[7])));
        });
        attention.sort(Comparator.comparing((Attention a) -> !a.down()).thenComparing(Attention::code, Comparator.nullsLast(Comparator.naturalOrder())));
        return new Criticality(period[0], period[1], machines.size(), classes, attention.stream().limit(50).toList());
    }

    // ---- cycle-based maintenance

    /**
     * {@code GET /manufacturing/cycles}: the machines with a cycle counter: the last reading, cycles a day over the last
     * 30 days, and each counter plan's next due point, cycles left and the day it will be reached at that rate (with its
     * open work order). Soonest due first.
     */
    public List<CycleMachine> cycles(UUID branchId, String sector, String line) {
        require("CYCLE_MAINTENANCE", "Cycle maintenance");
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, sectorsWith("CYCLE_MAINTENANCE"), p);
        p.put("field", ManufacturingRules.CYCLE_FIELD);
        p.put("since", AppTime.now().minusDays(30));
        if (line != null && !line.isBlank()) {
            where += " AND lower(a.attributes ->> 'production_line') = lower(:line)";
            p.put("line", line.strip());
        }
        LocalDate today = AppTime.today();
        record Row(UUID id, String code, String name, String line, String crit, BigDecimal last, OffsetDateTime lastAt, BigDecimal first,
                   OffsetDateTime firstAt) {
        }
        List<Row> rows = cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.name AS name, a.attributes ->> 'production_line' AS line, a.attributes ->> 'criticality' AS crit,
                               lr.value AS last_value, lr.read_at AS last_at, fr.value AS first_value, fr.read_at AS first_at
                        FROM asset a
                        LEFT JOIN LATERAL (SELECT m.value, m.read_at FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field
                             AND m.deleted_at IS NULL ORDER BY m.read_at DESC LIMIT 1) lr ON true
                        LEFT JOIN LATERAL (SELECT m.value, m.read_at FROM meter_reading m WHERE m.asset_id = a.id AND m.field_key = :field
                             AND m.deleted_at IS NULL AND m.read_at >= :since
                             AND NOT EXISTS (SELECT 1 FROM meter_reading z WHERE z.asset_id = a.id AND z.field_key = :field AND z.deleted_at IS NULL
                                             AND z.is_reset AND z.read_at > m.read_at)
                             ORDER BY m.read_at LIMIT 1) fr ON true
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                          AND (lr.value IS NOT NULL OR a.attributes ->> 'cycle_count' IS NOT NULL OR EXISTS (
                               SELECT 1 FROM plan_asset_state s JOIN maintenance_plan pl ON pl.id = s.plan_id
                               WHERE s.asset_id = a.id AND pl.meter_field_key = :field AND pl.deleted_at IS NULL AND s.deleted_at IS NULL))
                        """ + where + " ORDER BY a.code LIMIT " + MAX_MACHINES)
                .params(p)
                .list(r -> new Row((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3), r.getString(4), (BigDecimal) r.get(5),
                        offset(r.get(6)), (BigDecimal) r.get(7), offset(r.get(8))));
        if (rows.isEmpty()) return List.of();
        Map<UUID, List<Object[]>> plans = new HashMap<>();
        cs.sql("""
                        SELECT s.asset_id AS asset, pl.id AS plan_id, pl.name AS plan_name, pl.meter_interval AS interval_n, s.next_due_meter AS due,
                               ow.id AS wo_id, ow.number AS wo_number
                        FROM plan_asset_state s JOIN maintenance_plan pl ON pl.id = s.plan_id
                        LEFT JOIN LATERAL (SELECT w.id, w.number FROM work_order w WHERE w.plan_id = pl.id AND w.asset_id = s.asset_id
                             AND w.deleted_at IS NULL AND w.status IN\s""" + OPEN + """
                 LIMIT 1) ow ON true
                        WHERE s.asset_id IN (:assets) AND pl.meter_field_key = :field AND pl.active AND pl.deleted_at IS NULL AND s.deleted_at IS NULL
                        ORDER BY pl.name""")
                .param("assets", rows.stream().map(Row::id).toList()).param("field", ManufacturingRules.CYCLE_FIELD)
                .list(r -> plans.computeIfAbsent((UUID) r.get(0), k -> new ArrayList<>())
                        .add(new Object[]{r.get(1), r.getString(2), r.get(3), r.get(4), r.get(5), r.getString(6)}));
        List<CycleMachine> out = new ArrayList<>();
        for (Row r : rows) {
            Double rate = ManufacturingRules.perDay(r.first(), r.firstAt(), r.last(), r.lastAt());
            List<PlanLine> lines = plans.getOrDefault(r.id(), List.of()).stream().map(x -> {
                BigDecimal due = (BigDecimal) x[3];
                BigDecimal left = ManufacturingRules.left(due, r.last());
                return new PlanLine((UUID) x[0], (String) x[1], (BigDecimal) x[2], due, left, ManufacturingRules.projected(left, rate, today),
                        (UUID) x[4], (String) x[5]);
            }).toList();
            out.add(new CycleMachine(r.id(), r.code(), r.name(), r.line(), ManufacturingRules.criticality(r.crit()), r.last(), r.lastAt(), rate, lines));
        }
        Comparator<CycleMachine> soonest = Comparator.comparing((CycleMachine m) -> m.plans().stream().map(PlanLine::projectedDue)
                .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(LocalDate.MAX));
        out.sort(soonest.thenComparing(CycleMachine::code, Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    /**
     * {@code POST /manufacturing/cycles}: a shift's counter readings, each saved on its own as a meter reading (the plans
     * it reaches raise their work orders); one refused (not in reach, below the last reading) does not stop the others.
     * 400 {@code READINGS_REQUIRED}, {@code TOO_MANY_READINGS}.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CycleEntered enterCycles(CycleEntry in) {
        Boolean on = readTx.execute(s -> features.enabled("CYCLE_MAINTENANCE"));
        if (!Boolean.TRUE.equals(on)) throw notEnabled("Cycle maintenance");
        List<CycleIn> readings = in == null || in.readings() == null ? List.of() : in.readings();
        if (readings.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Give at least one reading.", "READINGS_REQUIRED");
        if (readings.size() > ManufacturingRules.MAX_READINGS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + ManufacturingRules.MAX_READINGS + " readings at once.", "TOO_MANY_READINGS");
        }
        List<CycleResult> results = new ArrayList<>();
        int saved = 0, created = 0;
        for (CycleIn r : readings) {
            if (r == null || r.assetId() == null || r.value() == null) {
                results.add(new CycleResult(r == null ? null : r.assetId(), false, 0, "READING_INVALID", "Give the machine and the counter value."));
                continue;
            }
            try {
                // the machine's own category has the counter (the meter engine takes any number field of the sector)
                Boolean counter = readTx.execute(s -> {
                    AssetLedger.AssetRef a = ledger.reachable(r.assetId());
                    return categories.fields(a.sectorCode(), a.categoryId()).stream().anyMatch(f -> ManufacturingRules.CYCLE_FIELD.equals(f.key()));
                });
                if (!Boolean.TRUE.equals(counter)) {
                    results.add(new CycleResult(r.assetId(), false, 0, "NO_CYCLE_COUNTER", "This machine has no cycle counter."));
                    continue;
                }
                MeterReadingService.Entered e = meters.add(r.assetId(), new MeterReadingService.ReadingIn(ManufacturingRules.CYCLE_FIELD, r.value(),
                        r.readAt(), false, null, MeterReading.Source.WEB));
                saved++;
                created += e.workOrdersCreated();
                results.add(new CycleResult(r.assetId(), true, e.workOrdersCreated(), null, null));
            } catch (ApiError e) {
                results.add(new CycleResult(r.assetId(), false, 0, e.getDetails(), e.getMessage()));
            }
        }
        return new CycleEntered(saved, readings.size() - saved, created, results);
    }

    public record ProductionLine(String line, int machines) {
    }

    /** {@code GET /manufacturing/lines}: the production lines of the machines in scope (the Production line field), with how many machines each. */
    public List<ProductionLine> lines(UUID branchId, String sector) {
        require("CYCLE_MAINTENANCE", "Cycle maintenance");
        Map<String, Object> p = new HashMap<>();
        String where = scope(branchId, sector, sectorsWith("CYCLE_MAINTENANCE"), p);
        Map<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        cs.sql("SELECT btrim(a.attributes ->> 'production_line') AS line, count(*) AS n FROM asset a WHERE a.deleted_at IS NULL"
                        + " AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND COALESCE(btrim(a.attributes ->> 'production_line'), '') <> ''"
                        + where + " GROUP BY 1").params(p)
                .list(r -> counts.merge(r.getString(0), ((Number) r.get(1)).intValue(), Integer::sum));
        return counts.entrySet().stream().map(e -> new ProductionLine(e.getKey(), e.getValue())).toList();
    }

    // ---- parts by machine

    /**
     * {@code GET /machines/{id}/parts}: the machine's parts list, each line with its stock in the stores in reach and how
     * many were issued to the machine's work orders in the last 12 months; and the parts of the catalogue marked as
     * compatible with the machine or its category that are not on the list yet.
     */
    public MachineParts machineParts(UUID assetId) {
        require("PARTS_BY_MACHINE", "Parts by machine");
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        List<MachinePart> rows = MachinePart.query(cs.getEm()).where(MachinePart._assetId, a.id()).andWhereIsNull(MachinePart._deletedAt).list();
        Map<UUID, Object[]> issued = new HashMap<>();
        cs.sql("""
                        SELECT pm.part_id AS part, -sum(pm.quantity) AS qty, max(pm.at) FILTER (WHERE pm.type = 'ISSUE') AS last_at
                        FROM part_movement pm JOIN work_order w ON w.id = pm.work_order_id
                        WHERE w.asset_id = :asset AND pm.type IN ('ISSUE', 'RETURN') AND pm.at >= :since GROUP BY pm.part_id""")
                .param("asset", a.id()).param("since", AppTime.now().minusMonths(12))
                .list(r -> issued.put((UUID) r.get(0), new Object[]{r.get(1), offset(r.get(2))}));
        List<MachinePartLine> lines = new ArrayList<>();
        Set<UUID> listed = new HashSet<>();
        for (MachinePart m : rows) {
            PartsService.PartView pv = parts.part(m.getPartId());
            Object[] use = issued.getOrDefault(m.getPartId(), new Object[]{BigDecimal.ZERO, null});
            lines.add(new MachinePartLine(m.getId(), pv.id(), pv.partNumber(), pv.name(), pv.unit(), m.getQuantity(), m.getPosition(), m.getNote(),
                    pv.onHand(), pv.belowMinimum(), (BigDecimal) use[0], (OffsetDateTime) use[1], m.getVersion()));
            listed.add(pv.id());
        }
        lines.sort(Comparator.comparing(MachinePartLine::partName, String.CASE_INSENSITIVE_ORDER));
        List<UUID> categories = cs.sql("SELECT p.id FROM asset_category me JOIN asset_category p ON me.path <@ p.path WHERE me.id = :cat")
                .param("cat", a.categoryId()).list(r -> (UUID) r.get(0));
        List<String> keys = new ArrayList<>(categories.stream().map(UUID::toString).toList());
        List<UUID> compatibleIds = cs.sql("""
                        SELECT x.id FROM part x WHERE x.deleted_at IS NULL AND x.active
                          AND (x.compatible -> 'assetIds' @> jsonb_build_array(CAST(:asset AS text))
                               OR jsonb_exists_any(COALESCE(x.compatible -> 'categoryIds', '[]'::jsonb), CAST(:cats AS text[])))
                        ORDER BY x.name LIMIT 100""")
                .param("asset", a.id().toString()).param("cats", "{" + String.join(",", keys) + "}")
                .list(r -> (UUID) r.get(0));
        List<CompatiblePart> compatible = compatibleIds.stream().filter(id -> !listed.contains(id)).map(parts::part)
                .map(pv -> new CompatiblePart(pv.id(), pv.partNumber(), pv.name(), pv.unit(), pv.onHand(), pv.belowMinimum())).toList();
        return new MachineParts(a.id(), a.code(), a.name(), lines, compatible);
    }

    /** {@code POST /machines/{id}/parts}: a part onto the machine's list. 400 {@code PART_REQUIRED}, {@code QUANTITY_INVALID}; 404; 409 {@code PART_ALREADY_LISTED}. */
    @Transactional
    public MachinePartLine addMachinePart(UUID assetId, MachinePartIn in) {
        require("PARTS_BY_MACHINE", "Parts by machine");
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        if (in == null || in.partId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the part.", "PART_REQUIRED");
        PartsService.PartView pv = parts.part(in.partId());
        boolean listed = MachinePart.query(cs.getEm()).where(MachinePart._assetId, a.id()).andWhere(MachinePart._partId, pv.id())
                .andWhereIsNull(MachinePart._deletedAt).count() > 0;
        if (listed) throw new ApiError(HttpStatus.CONFLICT, "This part is on the machine's list already: change its quantity.", "PART_ALREADY_LISTED");
        MachinePart m = new MachinePart();
        m.setId(JavaUtils.genId());
        m.setOrganisationId(CurrentUser.organisationId());
        m.setAssetId(a.id());
        m.setPartId(pv.id());
        m.setQuantity(ManufacturingRules.quantity(in.quantity()));
        m.setPosition(ManufacturingRules.text(in.position(), 80, "TEXT_TOO_LONG"));
        m.setNote(ManufacturingRules.text(in.note(), 500, "TEXT_TOO_LONG"));
        cs.save(m);
        cs.flush();
        return line(m);
    }

    /** {@code PATCH /machines/{id}/parts/{lineId}} {version, quantity, position, note}. */
    @Transactional
    public MachinePartLine updateMachinePart(UUID assetId, UUID lineId, MachinePartIn in) {
        require("PARTS_BY_MACHINE", "Parts by machine");
        MachinePart m = lineInReach(assetId, lineId);
        lock(m, in == null ? null : in.version());
        if (in.quantity() != null) m.setQuantity(ManufacturingRules.quantity(in.quantity()));
        if (in.position() != null) m.setPosition(ManufacturingRules.text(in.position(), 80, "TEXT_TOO_LONG"));
        if (in.note() != null) m.setNote(ManufacturingRules.text(in.note(), 500, "TEXT_TOO_LONG"));
        cs.save(m);
        cs.flush();
        return line(m);
    }

    /** {@code DELETE /machines/{id}/parts/{lineId}?version=}: off the list (the part stays in the catalogue). */
    @Transactional
    public void removeMachinePart(UUID assetId, UUID lineId, Long version) {
        require("PARTS_BY_MACHINE", "Parts by machine");
        MachinePart m = lineInReach(assetId, lineId);
        lock(m, version);
        m.setDeletedAt(AppTime.now());
        cs.save(m);
    }

    /** {@code GET /parts/{id}/machines}: the machines in reach that have the part on their list. */
    public List<PartMachine> partMachines(UUID partId) {
        require("PARTS_BY_MACHINE", "Parts by machine");
        PartsService.PartView pv = parts.part(partId);
        List<MachinePart> rows = MachinePart.query(cs.getEm()).where(MachinePart._partId, pv.id()).andWhereIsNull(MachinePart._deletedAt).list();
        if (rows.isEmpty()) return List.of();
        Map<String, Object> p = new HashMap<>();
        String where = scope(null, null, null, p);
        p.put("ids", rows.stream().map(MachinePart::getAssetId).distinct().toList());
        Map<UUID, Object[]> inReach = new HashMap<>();
        cs.sql("SELECT a.id AS id, a.code AS code, a.name AS name, a.branch_id AS branch_id FROM asset a WHERE a.id IN (:ids) AND a.deleted_at IS NULL"
                        + where).params(p)
                .list(r -> inReach.put((UUID) r.get(0), new Object[]{r.getString(1), r.getString(2), r.get(3)}));
        return rows.stream().filter(m -> inReach.containsKey(m.getAssetId())).map(m -> {
            Object[] a = inReach.get(m.getAssetId());
            return new PartMachine(m.getId(), m.getAssetId(), (String) a[0], (String) a[1], (UUID) a[2], m.getQuantity(), m.getPosition());
        }).sorted(Comparator.comparing(PartMachine::code, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    // ---- helpers

    private MachinePartLine line(MachinePart m) {
        PartsService.PartView pv = parts.part(m.getPartId());
        return new MachinePartLine(m.getId(), pv.id(), pv.partNumber(), pv.name(), pv.unit(), m.getQuantity(), m.getPosition(), m.getNote(),
                pv.onHand(), pv.belowMinimum(), BigDecimal.ZERO, null, m.getVersion());
    }

    /** The line, on this machine, the machine in reach (404 otherwise). */
    private MachinePart lineInReach(UUID assetId, UUID lineId) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        MachinePart m = lineId == null ? null : MachinePart.query(cs.getEm()).where(MachinePart._id, lineId).andWhere(MachinePart._assetId, a.id())
                .andWhereIsNull(MachinePart._deletedAt).execute();
        if (m == null) throw new ApiError(HttpStatus.NOT_FOUND, "Not on this machine's list", "NOT_FOUND");
        return m;
    }

    private void lock(MachinePart row, Long version) {
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(row, LockModeType.PESSIMISTIC_WRITE);
        if (version != row.getVersion()) throw new ApiError(HttpStatus.CONFLICT, "Changed by someone else. Reload it.", "VERSION_CONFLICT");
    }

    private void require(String feature, String name) {
        if (!features.enabled(feature)) throw notEnabled(name);
    }

    private static ApiError notEnabled(String name) {
        return new ApiError(HttpStatus.NOT_FOUND, "This is not part of this organisation's sectors (" + name + ").", "FEATURE_NOT_ENABLED");
    }

    /** The organisation's enabled sectors whose features include this one (Criticality: Manufacturing and Mining). */
    private List<String> sectorsWith(String feature) {
        return cs.sql("""
                        SELECT s.code FROM organisation_sector o JOIN sector s ON s.code = o.sector_code
                        WHERE o.organisation_id = :org AND o.deleted_at IS NULL AND o.status IN ('TRIAL', 'ACTIVE') AND :feature = ANY (s.features)""")
                .param("org", CurrentUser.organisationId()).param("feature", feature).list(r -> r.getString(0));
    }

    /**
     * The machine filter (on {@code a}): the given sectors (null: any), the branches in reach (narrowed to a branch and
     * those below), the sectors in reach, and the sector chosen in the switcher.
     */
    private String scope(UUID branchId, String sector, List<String> sectors, Map<String, Object> p) {
        StringBuilder w = new StringBuilder();
        if (sectors != null) {
            if (sectors.isEmpty()) return " AND false";
            w.append(" AND a.sector_code IN (:packSectors)");
            p.put("packSectors", sectors);
        }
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
        var scope = access.sectorScope();
        if (!scope.all()) {
            if (scope.codes().isEmpty()) return w.append(" AND false").toString();
            w.append(" AND a.sector_code IN (:reachSectors)");
            p.put("reachSectors", List.copyOf(scope.codes()));
        }
        if (sector != null && !sector.isBlank()) {
            String code = sector.strip().toUpperCase(Locale.ROOT);
            access.requireSector(code);
            w.append(" AND a.sector_code = :sector");
            p.put("sector", code);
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
