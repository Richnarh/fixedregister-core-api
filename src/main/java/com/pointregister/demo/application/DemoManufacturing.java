package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.maintenance.application.MaintenancePlanService;
import com.pointregister.maintenance.application.MeterReadingService;
import com.pointregister.maintenance.application.PartsService;
import com.pointregister.maintenance.application.WorkOrderCostService;
import com.pointregister.maintenance.application.WorkOrderService;
import com.pointregister.maintenance.domain.MaintenancePlan;
import com.pointregister.maintenance.domain.MaintenancePlanTask;
import com.pointregister.maintenance.domain.MeterReading;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.manufacturing.application.ManufacturingService;
import com.pointregister.utils.AppTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.*;

/**
 * The Manufacturing pilot's own features (Phase 9): its machines classed A, B, C on four production lines; a spare
 * parts store with a catalogue of forty parts (some below their minimum); each machine's parts list; a cycle plan per
 * production category, and a month of daily counter readings on every machine with a counter (the plans raise their
 * work orders as the counters pass the due points); two months of breakdowns with parts issued, some A machines still
 * down. So criticality, cycle maintenance and parts by machine have plenty to show. Once (when it has no parts list).
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoManufacturing {
    private static final String[][] CATALOGUE = {
            {"BLT-A42", "V-belt A42", "Drive"}, {"BLT-B60", "V-belt B60", "Drive"}, {"BLT-TB8M", "Timing belt 8M-1200", "Drive"},
            {"BRG-6205", "Bearing 6205-2RS", "Bearings"}, {"BRG-6305", "Bearing 6305-2RS", "Bearings"}, {"BRG-UCP208", "Pillow block UCP208", "Bearings"},
            {"BRG-NU210", "Roller bearing NU210", "Bearings"}, {"SEL-OR40", "O-ring kit 40 pcs", "Seals"}, {"SEL-MS35", "Mechanical seal 35 mm", "Seals"},
            {"SEL-LIP50", "Lip seal 50x72x8", "Seals"}, {"FLT-AIR90", "Compressor air filter", "Filters"}, {"FLT-OIL90", "Compressor oil filter", "Filters"},
            {"FLT-SEP90", "Air-oil separator", "Filters"}, {"FLT-HYD10", "Hydraulic filter 10 micron", "Filters"}, {"NZL-FIL", "Filling nozzle", "Filling"},
            {"VLV-FIL", "Filling valve kit", "Filling"}, {"CAP-HD", "Capper head chuck", "Capping"}, {"CAP-SPR", "Capper spring set", "Capping"},
            {"CNV-CH12", "Conveyor chain 12B (m)", "Conveying"}, {"CNV-SPR", "Conveyor sprocket 12B-20", "Conveying"}, {"CNV-GD", "Conveyor guide rail (m)", "Conveying"},
            {"MTR-1K5", "Motor 1.5 kW", "Electrical"}, {"MTR-4K0", "Motor 4 kW", "Electrical"}, {"VFD-4K", "Variable speed drive 4 kW", "Electrical"},
            {"SNS-PRX", "Proximity sensor M18", "Electrical"}, {"SNS-PHO", "Photo-eye sensor", "Electrical"}, {"CNT-25A", "Contactor 25 A", "Electrical"},
            {"FUS-10A", "Fuse 10 A (pack)", "Electrical"}, {"HTR-SL", "Sealing heater element", "Packaging"}, {"KNF-CUT", "Cutting knife", "Packaging"},
            {"PNT-CYL", "Pneumatic cylinder 32x100", "Pneumatics"}, {"PNT-SOL", "Solenoid valve 5/2", "Pneumatics"}, {"PNT-FRL", "Air service unit", "Pneumatics"},
            {"LUB-GR", "Grease cartridge 400 g", "Lubricants"}, {"LUB-OIL", "Gear oil 220 (l)", "Lubricants"}, {"BLR-GSK", "Boiler gasket set", "Boiler"},
            {"BLR-SFV", "Boiler safety valve", "Boiler"}, {"CHL-FAN", "Chiller condenser fan", "Chiller"}, {"FLK-TYR", "Forklift tyre", "Forklift"},
            {"FLK-FLT", "Forklift engine filter kit", "Forklift"}};
    private static final String[] POSITIONS = {"Main drive", "Infeed", "Outfeed", "Gearbox", "Head", "Motor end", "Drive end", "Control panel", "Frame"};
    private static final String[] FAULTS = {"Jammed", "Motor tripped", "Belt snapped", "Bearing noise", "Sensor fault", "Leaking", "Overheating",
            "Will not start"};

    private final DemoOrganisations orgs;
    private final AssetService assets;
    private final CategoryService categories;
    private final PartsService parts;
    private final MaintenancePlanService plans;
    private final MeterReadingService meters;
    private final WorkOrderService workOrders;
    private final WorkOrderCostService costs;
    private final ManufacturingService manufacturing;

    DemoManufacturing(DemoOrganisations orgs, AssetService assets, CategoryService categories, PartsService parts, MaintenancePlanService plans,
                      MeterReadingService meters, WorkOrderService workOrders, WorkOrderCostService costs, ManufacturingService manufacturing) {
        this.orgs = orgs;
        this.assets = assets;
        this.categories = categories;
        this.parts = parts;
        this.plans = plans;
        this.meters = meters;
        this.workOrders = workOrders;
        this.costs = costs;
        this.manufacturing = manufacturing;
    }

    void build(String pilotName) {
        DemoContext d = orgs.context(pilotName + " (Manufacturing pilot)", "@manufacturing.pilot.test", 9000L + "MANUFACTURING".hashCode());
        if (!orgs.exists(d.email("owner"))) return;
        orgs.load(d, Map.of(), Map.of());
        if (orgs.has(d, "machine_part")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " manufacturing");
        Random r = d.random;
        List<AssetService.AssetView> machines = d.created.stream().filter(a -> "MANUFACTURING".equals(a.sectorCode())).toList();
        d.as("owner", () -> {
            // the classes and lines: one machine in five is A, two are B, the rest C
            Map<UUID, Boolean> counter = new HashMap<>();
            Map<UUID, String> criticality = new HashMap<>();
            for (int i = 0; i < machines.size(); i++) {
                AssetService.AssetView a = machines.get(i);
                int k = i;
                String crit = k % 5 == 0 ? "A" : k % 5 <= 2 ? "B" : "C";
                criticality.put(a.id(), crit);
                boolean hasCounter = counter.computeIfAbsent(a.categoryId(), cat -> categories.fields(a.sectorCode(), cat).stream()
                        .anyMatch(f -> "cycle_count".equals(f.key())));
                c.run("machine", () -> {
                    AssetService.AssetView now = assets.get(a.id());
                    ObjectNode attrs = now.attributes() == null ? tools.jackson.databind.node.JsonNodeFactory.instance.objectNode()
                            : ((ObjectNode) now.attributes()).deepCopy();
                    if (categories.fields(a.sectorCode(), a.categoryId()).stream().anyMatch(f -> "criticality".equals(f.key()))) attrs.put("criticality", crit);
                    if (categories.fields(a.sectorCode(), a.categoryId()).stream().anyMatch(f -> "production_line".equals(f.key()))) {
                        attrs.put("production_line", "Line " + (1 + k % 4));
                    }
                    assets.update(a.id(), new AssetService.AssetChange(now.version(), null, null, null, null, null, null, null, null, null, null,
                            null, null, null, null, null, null, attrs, null));
                });
            }
            // the store and its catalogue: a few parts below their minimum
            UUID store = d.branch.get("head") == null ? null : parts.createStore(new PartsService.StoreIn(null, "Plant Spares Store",
                    d.branch.get("head"), null, null, true)).id();
            List<UUID> catalogue = new ArrayList<>();
            for (int i = 0; i < CATALOGUE.length; i++) {
                String[] p = CATALOGUE[i];
                int k = i;
                c.run("part", () -> {
                    PartsService.PartView pv = parts.createPart(new PartsService.PartIn(null, p[0], p[1], p[1].endsWith("(m)") ? "m"
                            : p[1].endsWith("(l)") ? "l" : "each", p[2], null, null, null, true));
                    catalogue.add(pv.id());
                    if (store == null) return;
                    int min = 2 + k % 4;
                    parts.setLevels(pv.id(), new PartsService.Levels(0L, store, BigDecimal.valueOf(min), BigDecimal.valueOf(min + 3)));
                    int qty = k % 7 == 0 ? Math.max(1, min - 1) : min + 4 + r.nextInt(20);
                    parts.move(new PartsService.MovementIn(PartsService.MovementKind.RECEIVE, pv.id(), store, null, BigDecimal.valueOf(qty),
                            BigDecimal.valueOf(40 + r.nextInt(2500)), "GRN-" + p[0], "Opening stock"));
                });
            }
            if (catalogue.isEmpty()) {
                c.report();
                return;
            }
            // each machine's parts list: three to six lines
            Map<UUID, List<UUID>> partsOf = new HashMap<>();
            for (AssetService.AssetView a : machines) {
                int lines = 3 + r.nextInt(4);
                Set<UUID> picked = new LinkedHashSet<>();
                while (picked.size() < Math.min(lines, catalogue.size())) picked.add(catalogue.get(r.nextInt(catalogue.size())));
                partsOf.put(a.id(), List.copyOf(picked));
                for (UUID part : picked) {
                    c.run("parts list", () -> manufacturing.addMachinePart(a.id(), new ManufacturingService.MachinePartIn(null, part,
                            BigDecimal.valueOf(1 + r.nextInt(4)), POSITIONS[r.nextInt(POSITIONS.length)], null)));
                }
            }
            // a cycle plan per category with a counter, then a month of daily counter readings
            Set<UUID> planned = new HashSet<>();
            for (AssetService.AssetView a : machines) {
                if (!Boolean.TRUE.equals(counter.get(a.categoryId())) || !planned.add(a.categoryId())) continue;
                c.run("cycle plan", () -> plans.create(new MaintenancePlanService.PlanIn("Lubrication every 50,000 cycles (" + a.categoryName() + ")",
                        MaintenancePlan.PlanType.PREVENTIVE, null, a.categoryId(), d.branch.get("head"), null, null, "cycle_count", new BigDecimal("50000"),
                        MaintenancePlan.Rule.METER, MaintenancePlan.Basis.FLOATING, null, null, new BigDecimal("2000"), WorkOrder.Priority.NORMAL,
                        null, null, null, null, "Lubricate and check every 50,000 cycles",
                        List.of(new MaintenancePlanService.TaskIn("Lubricate the moving parts", MaintenancePlanTask.Kind.CHECK, null, false),
                                new MaintenancePlanService.TaskIn("Check the belts and chains", MaintenancePlanTask.Kind.CHECK, null, true),
                                new MaintenancePlanService.TaskIn("Check the guards and the emergency stop", MaintenancePlanTask.Kind.CHECK, null, true)))));
            }
            for (AssetService.AssetView a : machines) {
                if (!Boolean.TRUE.equals(counter.get(a.categoryId()))) continue;
                long value = r.nextInt(40000);
                int perDay = 1200 + r.nextInt(3800);
                for (int day = 30; day >= 0; day--) {
                    value += perDay + r.nextInt(perDay / 4 + 1) - perDay / 8;
                    long v = value;
                    int ago = day;
                    c.run("counter reading", () -> meters.add(a.id(), new MeterReadingService.ReadingIn("cycle_count", BigDecimal.valueOf(v),
                            AppTime.now().minusDays(ago).minusHours(1), false, null, MeterReading.Source.WEB)));
                }
            }
            // two months of breakdowns, parts issued from the store; some A machines still down
            int downNow = 0;
            for (int i = 0; i < machines.size(); i++) {
                AssetService.AssetView a = machines.get(i);
                int count = "A".equals(criticality.get(a.id())) ? 2 + r.nextInt(2) : r.nextInt(2);
                for (int j = 0; j < count; j++) {
                    int opened = 24 + r.nextInt(1400);
                    int repair = 1 + r.nextInt("A".equals(criticality.get(a.id())) ? 10 : 36);
                    List<UUID> mine = partsOf.getOrDefault(a.id(), List.of());
                    c.run("breakdown", () -> {
                        UUID w = create(a.id(), FAULTS[r.nextInt(FAULTS.length)], "A".equals(criticality.get(a.id())));
                        assign(d, w);
                        workOrders.start(w, new WorkOrderService.Step(v(w), "Fitter on the machine"));
                        if (store != null && !mine.isEmpty()) {
                            UUID part = mine.get(r.nextInt(mine.size()));
                            try {
                                costs.parts(w, new WorkOrderCostService.PartsIn(v(w), WorkOrderCostService.PartAction.ISSUE, part, store, BigDecimal.ONE,
                                        "Replaced"));
                            } catch (RuntimeException e) {
                                // out of stock: repaired without it
                            }
                        }
                        workOrders.complete(w, new WorkOrderService.Completion(v(w), Asset.Condition.GOOD, false, null, "Repaired, line running",
                                false, true, true));
                        orgs.backdateWork(d, w, opened, Math.max(0, opened - repair));
                    });
                }
                if ("A".equals(criticality.get(a.id())) && downNow < 3) {
                    downNow++;
                    c.run("down now", () -> {
                        UUID w = create(a.id(), "Gearbox failure: waiting for parts", true);
                        assign(d, w);
                        orgs.backdateWork(d, w, 5 + r.nextInt(40), null);
                    });
                }
            }
        });
        c.report();
    }

    private UUID create(UUID asset, String title, boolean critical) {
        return workOrders.create(new WorkOrderService.NewWorkOrder(asset, WorkOrder.Type.CORRECTIVE,
                critical ? WorkOrder.Priority.CRITICAL : WorkOrder.Priority.HIGH, title, null, true, null, null)).workOrder().id();
    }

    private void assign(DemoContext d, UUID id) {
        workOrders.assign(id, new WorkOrderService.Assignment(v(id), d.membership("manager"), null, null, false, null, null));
    }

    private long v(UUID id) {
        return workOrders.get(id).workOrder().version();
    }
}
