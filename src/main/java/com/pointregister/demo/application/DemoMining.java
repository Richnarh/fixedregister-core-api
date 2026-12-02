package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.maintenance.application.MeterReadingService;
import com.pointregister.maintenance.application.WorkOrderService;
import com.pointregister.maintenance.domain.MeterReading;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.mining.application.MiningService;
import com.pointregister.mining.domain.MiningComponentFit;
import com.pointregister.movement.application.MovementService;
import com.pointregister.movement.domain.Movement;
import com.pointregister.utils.AppTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * The Mining pilot's own features (Phase 9): its machines with fleet numbers and classes, two months of daily engine
 * hours; an engine and a transmission on each heavy machine (some near or past their expected life, a few rebuilt
 * before), breakdowns with their downtime for the availability report, and moves between the pits on a lowbed (some on
 * the road, one machine driven the last stretch). Once (when it has no component fitted).
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoMining {
    private static final String[] FAULTS = {"Hydraulic hose burst", "Engine overheating", "Track tension lost", "Brake fault",
            "Electrical fault", "Final drive leaking", "Turbo failure", "Cracked boom weld"};

    private final DemoOrganisations orgs;
    private final AssetService assets;
    private final CategoryService categories;
    private final MeterReadingService meters;
    private final WorkOrderService workOrders;
    private final MovementService movements;
    private final MiningService mining;

    DemoMining(DemoOrganisations orgs, AssetService assets, CategoryService categories, MeterReadingService meters, WorkOrderService workOrders,
               MovementService movements, MiningService mining) {
        this.orgs = orgs;
        this.assets = assets;
        this.categories = categories;
        this.meters = meters;
        this.workOrders = workOrders;
        this.movements = movements;
        this.mining = mining;
    }

    void build(String pilotName) {
        DemoContext d = orgs.context(pilotName + " (Mining pilot)", "@mining.pilot.test", 9000L + "MINING".hashCode());
        if (!orgs.exists(d.email("owner"))) return;
        // the pilot's pits by their codes (DemoVolume.packPilot): the head office's, the branch and the depot
        orgs.load(d, Map.of("north", "BR1", "depot", "DP1"), Map.of());
        if (orgs.has(d, "mining_component_fit")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " mining");
        Random r = d.random;
        Map<String, UUID> leaf = new HashMap<>();
        d.as("owner", () -> d.leaves("MINING").forEach(x -> leaf.put(x.code(), x.id())));
        List<AssetService.AssetView> pilot = d.created.stream().filter(a -> "MINING".equals(a.sectorCode())).toList();
        Map<UUID, Boolean> metered = new HashMap<>();
        List<AssetService.AssetView> machines = pilot.stream().filter(a -> metered.computeIfAbsent(a.categoryId(),
                cat -> d.as("owner", () -> categories.fields(a.sectorCode(), cat).stream().anyMatch(f -> "engine_hours".equals(f.key()))))).toList();
        Map<UUID, BigDecimal> hoursNow = new HashMap<>();
        d.as("owner", () -> {
            // fleet numbers and classes
            for (int i = 0; i < machines.size(); i++) {
                AssetService.AssetView a = machines.get(i);
                int k = i;
                c.run("machine", () -> {
                    AssetService.AssetView now = assets.get(a.id());
                    ObjectNode attrs = now.attributes() == null ? tools.jackson.databind.node.JsonNodeFactory.instance.objectNode()
                            : ((ObjectNode) now.attributes()).deepCopy();
                    var fields = categories.fields(a.sectorCode(), a.categoryId());
                    if (fields.stream().anyMatch(f -> "fleet_number".equals(f.key()))) attrs.put("fleet_number", prefix(a.categoryName()) + "-" + (10 + k));
                    if (fields.stream().anyMatch(f -> "criticality".equals(f.key()))) attrs.put("criticality", k % 3 == 0 ? "A" : k % 3 == 1 ? "B" : "C");
                    assets.update(a.id(), new AssetService.AssetChange(now.version(), null, null, null, null, null, null, null, null, null, null,
                            null, null, null, null, null, null, attrs, null));
                });
            }
            // two months of daily engine hours, 8 to 20 a day
            for (AssetService.AssetView a : machines) {
                double value = 2000 + r.nextInt(18000);
                int perDay = 8 + r.nextInt(13);
                for (int day = 60; day >= 0; day--) {
                    value += perDay - 2 + r.nextInt(5);
                    double v = value;
                    int ago = day;
                    c.run("engine hours", () -> meters.add(a.id(), new MeterReadingService.ReadingIn("engine_hours", BigDecimal.valueOf(Math.round(v)),
                            AppTime.now().minusDays(ago).minusHours(2), false, null, MeterReading.Source.WEB)));
                }
                hoursNow.put(a.id(), BigDecimal.valueOf(Math.round(value)));
            }
            // an engine and a transmission on each heavy machine (up to 30), registered and fitted two months ago
            List<AssetService.AssetView> heavy = machines.stream().filter(a -> !a.categoryName().toLowerCase(Locale.ROOT).contains("light")
                    && !a.categoryName().toLowerCase(Locale.ROOT).contains("generator") && !a.categoryName().toLowerCase(Locale.ROOT).contains("pump"))
                    .limit(30).toList();
            for (int i = 0; i < heavy.size(); i++) {
                AssetService.AssetView m = heavy.get(i);
                for (String kind : List.of("ENGINES", "TRANSMISSIONS")) {
                    UUID cat = leaf.get(kind);
                    if (cat == null) continue;
                    int k = i;
                    boolean engine = "ENGINES".equals(kind);
                    int life = engine ? 15000 : 12000;
                    // most mid-life, one in four near its life, one in eight past it
                    int hours = k % 8 == 0 ? life - 200 + r.nextInt(400) : k % 4 == 0 ? (int) (life * 0.85) : 1500 + r.nextInt(life / 2);
                    c.run("component", () -> {
                        ObjectNode attrs = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                        attrs.put("component_life_hours", life);
                        attrs.put("component_hours", hours);
                        attrs.put("serial_number", (engine ? "ENG-" : "TRN-") + (40000 + k * 7));
                        AssetService.AssetView comp = assets.create(new AssetService.NewAsset(cat, m.branchId(), null, null, null, null,
                                (engine ? "Engine for " : "Transmission for ") + m.name(), "Major component", Asset.Status.IN_USE, Asset.Condition.GOOD,
                                Asset.Condition.GOOD, LocalDate.now().minusYears(2), BigDecimal.valueOf(engine ? 420000 : 260000), "GHS",
                                engine ? "Mantrac Ghana" : "Komatsu Ghana", "INV-C" + k, LocalDate.now().minusYears(2), 60, attrs));
                        BigDecimal machineNow = hoursNow.getOrDefault(m.id(), BigDecimal.valueOf(5000));
                        // a few were rebuilt once before this fit
                        if (k % 5 == 2) {
                            mining.fit(comp.id(), new MiningService.FitIn(m.id(), BigDecimal.valueOf(hours), machineNow.subtract(BigDecimal.valueOf(1400)),
                                    AppTime.now().minusDays(400), "Fitted new"));
                            long version = mining.component(comp.id()).component().fitVersion();
                            mining.remove(comp.id(), new MiningService.RemoveIn(version, MiningComponentFit.Reason.REBUILD,
                                    machineNow.subtract(BigDecimal.valueOf(900)), true, AppTime.now().minusDays(120), "Rebuilt at the workshop"));
                            mining.fit(comp.id(), new MiningService.FitIn(m.id(), BigDecimal.ZERO, machineNow.subtract(BigDecimal.valueOf(800)),
                                    AppTime.now().minusDays(100), "Refitted after rebuild"));
                        } else {
                            mining.fit(comp.id(), new MiningService.FitIn(m.id(), BigDecimal.valueOf(hours),
                                    machineNow.subtract(BigDecimal.valueOf(600 + r.nextInt(300))), AppTime.now().minusDays(60), null));
                        }
                    });
                }
            }
            // breakdowns over two months, with their downtime (some machines still down)
            int stillDown = 0;
            for (int i = 0; i < machines.size(); i++) {
                AssetService.AssetView m = machines.get(i);
                int count = r.nextInt(3);
                for (int j = 0; j < count; j++) {
                    int opened = 24 + r.nextInt(1400);
                    int repair = 2 + r.nextInt(48);
                    c.run("breakdown", () -> {
                        UUID w = create(m.id(), FAULTS[r.nextInt(FAULTS.length)]);
                        assign(d, w);
                        workOrders.start(w, new WorkOrderService.Step(v(w), "Fitter at the machine"));
                        workOrders.complete(w, new WorkOrderService.Completion(v(w), Asset.Condition.GOOD, false, null, "Back to work", false, true, true));
                        orgs.backdateWork(d, w, opened, Math.max(0, opened - repair));
                    });
                }
                if (i % 7 == 3 && stillDown < 3) {
                    stillDown++;
                    c.run("down now", () -> {
                        UUID w = create(m.id(), "Waiting for a replacement final drive");
                        assign(d, w);
                        orgs.backdateWork(d, w, 10 + r.nextInt(60), null);
                    });
                }
            }
        });
        // moves between the pits on the lowbed: received (one machine driven the last stretch), and some on the road
        UUID head = d.branch.get("head");
        UUID north = d.branch.get("north");
        if (head != null && north != null) {
            d.as("manager", () -> {
                // machines at the head office or the depot, free to go
                UUID depot = d.branch.get("depot");
                List<AssetService.AssetView> movable = d.live(machines, a -> (head.equals(a.branchId()) || a.branchId().equals(depot))
                        && DemoContext.free(a), 6);
                for (int i = 0; i < movable.size(); i++) {
                    AssetService.AssetView a = movable.get(i);
                    int k = i;
                    c.run("site transfer", () -> {
                        MovementService.MovementView mv = movements.create(new MovementService.NewMovement(Movement.Type.BRANCH_TO_BRANCH, a.branchId(), north,
                                null, null, null, "LB-" + (200 + k), "To the north pit for the new bench", AppTime.today().plusDays(1), null,
                                "Lowbed LB-2", "GW 4410-20", "WB-" + (88000 + k), List.of(a.id())));
                        MovementService.MovementView sent = movements.dispatch(mv.movement().id(), new MovementService.Dispatch(mv.movement().version(),
                                List.of(new MovementService.ScannedItem(a.id(), null, null, null)), null, "Lowbed LB-2", "GW 4410-20", null, null, null, null));
                        if (k % 3 != 0) {
                            movements.receive(sent.movement().id(), new MovementService.Receipt(sent.movement().version(),
                                    List.of(new MovementService.ScannedItem(a.id(), null, null, null)), null, null, null));
                            BigDecimal before = hoursNow.getOrDefault(a.id(), BigDecimal.valueOf(5000));
                            // carried on the lowbed; the second one was driven the last stretch
                            meters.add(a.id(), new MeterReadingService.ReadingIn("engine_hours", before.add(BigDecimal.valueOf(k == 2 ? 6 : 0)),
                                    AppTime.now().plusSeconds(1), false, null, MeterReading.Source.WEB));
                        }
                    });
                }
            });
        }
        c.report();
    }

    private static String prefix(String category) {
        String c = category.toLowerCase(Locale.ROOT);
        if (c.contains("excavator")) return "EX";
        if (c.contains("haul") || c.contains("truck")) return "HT";
        if (c.contains("loader") || c.contains("dozer")) return "LD";
        if (c.contains("drill")) return "DR";
        if (c.contains("grader")) return "GR";
        if (c.contains("light")) return "LV";
        return "PL";
    }

    private UUID create(UUID asset, String title) {
        return workOrders.create(new WorkOrderService.NewWorkOrder(asset, WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.HIGH, title, null, true,
                null, null)).workOrder().id();
    }

    private void assign(DemoContext d, UUID id) {
        workOrders.assign(id, new WorkOrderService.Assignment(v(id), d.membership("manager"), null, null, false, null, null));
    }

    private long v(UUID id) {
        return workOrders.get(id).workOrder().version();
    }
}
