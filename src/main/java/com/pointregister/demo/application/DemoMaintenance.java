package com.pointregister.demo.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.approval.application.ApprovalService;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.CategoryAdminService;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.maintenance.application.*;
import com.pointregister.maintenance.domain.*;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.movement.domain.ThirdParty;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Maintenance: technicians, vendors and their service contracts, spare parts in stores, meters and their readings,
 * maintenance plans (calendar and meter) with the preventive work orders the scheduler opens from them, corrective
 * and emergency work in every status with its labour, parts and vendor costs, and fault reports.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoMaintenance {
    private static final Logger log = LoggerFactory.getLogger(DemoMaintenance.class);
    static final String RUNNING_HOURS = "running_hours";
    static final String ODOMETER = "odometer_km";

    private final DemoOrganisations orgs;
    private final MaintenanceSettingsService settings;
    private final MaintenancePlanService plans;
    private final MeterReadingService meters;
    private final WorkOrderService workOrders;
    private final WorkOrderCostService costs;
    private final FaultRequestService faults;
    private final ServiceContractService contracts;
    private final PartsService parts;
    private final StoreCountService storeCounts;
    private final MaintenanceScheduler scheduler;
    private final ThirdPartyService thirdParties;
    private final CategoryAdminService categoryAdmin;
    private final ApprovalService approvals;

    DemoMaintenance(DemoOrganisations orgs, MaintenanceSettingsService settings, MaintenancePlanService plans, MeterReadingService meters,
                    WorkOrderService workOrders, WorkOrderCostService costs, FaultRequestService faults, ServiceContractService contracts,
                    PartsService parts, StoreCountService storeCounts, MaintenanceScheduler scheduler, ThirdPartyService thirdParties, CategoryAdminService categoryAdmin,
                    ApprovalService approvals) {
        this.orgs = orgs;
        this.settings = settings;
        this.plans = plans;
        this.meters = meters;
        this.workOrders = workOrders;
        this.costs = costs;
        this.faults = faults;
        this.contracts = contracts;
        this.parts = parts;
        this.storeCounts = storeCounts;
        this.scheduler = scheduler;
        this.thirdParties = thirdParties;
        this.categoryAdmin = categoryAdmin;
        this.approvals = approvals;
    }

    // ---- Ridgeview

    void ridgeview(DemoContext d) {
        if (orgs.has(d, "maintenance_plan")) {
            log.info("Demo data: {} has maintenance already", d.name);
            storeCounts(d);
            return;
        }
        if (!d.people.containsKey("technician")) {
            orgs.person(d, "technician", "Kwesi Arthur", "TECHNICIAN", "head", Membership.BranchScope.ALL, List.of(), List.of());
        }
        if (!d.people.containsKey("tema.technician")) {
            orgs.person(d, "tema.technician", "Ebo Taylor", "TECHNICIAN", "tema", Membership.BranchScope.SELECTED, List.of(), List.of());
        }
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " maintenance");
        Map<String, UUID> vendor = new HashMap<>();
        d.as("owner", () -> {
            // targets stay the standard ones; a tenth over the approved cost is tolerated; the public QR fault page stays off
            var now = settings.settings();
            c.run("settings", () -> settings.update(new MaintenanceSettingsService.SettingsChange(now.version(), null, new BigDecimal("10"),
                    new BigDecimal("60"), false, 7)));
            c.run("approval rule", () -> approvals.create(new ApprovalService.NewRule(ApprovalRule.Subject.WORK_ORDER, null, new BigDecimal("10000"), 1,
                    "ADMIN", "An Admin approves repairs estimated at GHS 10,000 or more")));
            c.run("rates", () -> {
                costs.setRate(d.membership("technician"), new BigDecimal("45"));
                costs.setRate(d.membership("tema.technician"), new BigDecimal("38"));
            });
            meterFields(d, c);
            c.run("vendor", () -> vendor.put("fleet", vendor(d, "Prime Fleet Services", "Kofi Ansah", "+233244551100", "fleet@primefleet.test")));
            c.run("vendor", () -> vendor.put("cool", vendor(d, "CoolAir Ghana", "Linda Owusu", "+233208776655", "service@coolair.test")));
            c.run("vendor", () -> vendor.put("lab", vendor(d, "LabCal Ghana", "Dr. Mensah", "+233302777123", "calibration@labcal.test")));
            c.run("vendor", () -> vendor.put("power", vendor(d, "PowerGen Services", "Samuel Tetteh", "+233244000222", "service@powergen.test")));
        });
        d.as("manager", () -> {
            UUID vehicles = category(d, "GENERAL_BUSINESS", "VEHICLES");
            UUID generators = category(d, "GENERAL_BUSINESS", "GENERATORS");
            UUID officeEquipment = category(d, "GENERAL_BUSINESS", "OFFICE_EQUIPMENT");
            UUID lab = category(d, "EDUCATION", "LABORATORY");
            // service contracts: the air conditioners (one ending this month), the fleet, the generators
            c.run("contract", () -> contracts.create(new ServiceContractService.ContractIn(null, vendor.get("cool"), "AMC-2026-014",
                    new ServiceContractService.ScopeIn(List.of(), officeEquipment == null ? List.of() : List.of(officeEquipment), List.of()),
                    AppTime.today().minusMonths(11), AppTime.today().plusDays(20), new BigDecimal("18000"), "GHS", "Quarterly in advance", 4,
                    Map.of(WorkOrder.Priority.HIGH, new MaintenanceRules.Target(8, 48)), false, "Annual maintenance of the air conditioners", true)));
            c.run("contract", () -> contracts.create(new ServiceContractService.ContractIn(null, vendor.get("fleet"), "FLEET-2026-03",
                    new ServiceContractService.ScopeIn(List.of(), vehicles == null ? List.of() : List.of(vehicles), List.of()),
                    AppTime.today().minusMonths(4), AppTime.today().plusMonths(8), new BigDecimal("42000"), "GHS", "Monthly", 12, null, true,
                    "Servicing of the fleet, parts included", true)));
            c.run("contract", () -> {
                ServiceContractService.ScopeIn scope = new ServiceContractService.ScopeIn(List.of(),
                        generators == null ? List.of() : List.of(generators), List.of());
                ServiceContractService.ContractView cv = contracts.create(new ServiceContractService.ContractIn(null, vendor.get("power"),
                        "GEN-2025-77", scope, AppTime.today().minusMonths(14), AppTime.today().minusMonths(2), new BigDecimal("9600"), "GHS",
                        "Yearly", 2, null, false, "Expired: renewal under discussion", true));
                // created active; ended by hand, as the office would once it lapsed
                contracts.update(cv.id(), new ServiceContractService.ContractIn(cv.version(), vendor.get("power"), "GEN-2025-77", scope,
                        AppTime.today().minusMonths(14), AppTime.today().minusMonths(2), new BigDecimal("9600"), "GHS", "Yearly", 2, null, false,
                        "Expired: renewal under discussion", false));
            });
            Map<String, UUID> part = stores(d, c, vendor.get("fleet"));
            meterReadings(d, c);
            // plans: meter and calendar, on categories and on one asset
            UUID head = d.branch.get("head");
            c.run("plan", () -> plans.create(plan("Pickup 5,000 km service", MaintenancePlan.PlanType.PREVENTIVE, null, vehicles, head, null,
                    ODOMETER, new BigDecimal("5000"), MaintenancePlan.Rule.METER, null, new BigDecimal("500"), vendor.get("fleet"), null,
                    List.of(task("Change the engine oil and filter"), task("Check the brakes"), value("Tyre tread depth", "mm")),
                    part.containsKey("oil") ? List.of(new MaintenancePlanService.ExpectedPart(part.get("oil"), BigDecimal.ONE)) : List.of())));
            c.run("plan", () -> plans.create(plan("Generator 250-hour service", MaintenancePlan.PlanType.PREVENTIVE, null, generators, head, null,
                    RUNNING_HOURS, new BigDecimal("250"), MaintenancePlan.Rule.METER, null, new BigDecimal("25"), null, d.membership("tema.technician"),
                    List.of(task("Change the oil and the fuel filter"), task("Test the automatic changeover"), value("Battery voltage", "V")), List.of())));
            c.run("plan", () -> plans.create(plan("Air conditioner quarterly service", MaintenancePlan.PlanType.PREVENTIVE, null, officeEquipment, head, 3,
                    null, null, MaintenancePlan.Rule.CALENDAR, AppTime.today().minusDays(85), null, vendor.get("cool"), null,
                    List.of(task("Clean the filters"), task("Check the gas pressure"), value("Outlet temperature", "°C")), List.of())));
            c.run("plan", () -> plans.create(plan("Microscope annual calibration", MaintenancePlan.PlanType.CALIBRATION, null, lab, head, 12,
                    null, null, MaintenancePlan.Rule.CALENDAR, AppTime.today().minusDays(355), null, vendor.get("lab"), null,
                    List.of(task("Calibrate the stage micrometer"), task("Check the light source")), List.of())));
            c.run("plan", () -> plans.create(plan("Generator monthly safety inspection", MaintenancePlan.PlanType.INSPECTION,
                    d.named("Diesel generator 60 kVA 1").id(), null, null, 1, null, null, MaintenancePlan.Rule.CALENDAR,
                    AppTime.today().minusDays(25), null, null, d.membership("tema.technician"),
                    List.of(task("Fire extinguisher pressure in the green"), task("No fuel leaks"), task("Exhaust clear")), List.of(), true)));
        });
        // the scheduler opens the preventive work that is due, as it does every night
        c.run("scheduler", () -> scheduler.runAll(AppTime.today()));
        d.as("manager", () -> story(d, c, vendor));
        List<AssetService.AssetView> pool = new ArrayList<>(d.created);
        d.as("manager", () -> randomWork(d, c, pool, Math.max(15, pool.size() / 25), List.of("technician")));
        d.as("manager", () -> randomFaults(d, c, pool, Math.max(8, pool.size() / 50)));
        c.report();
        storeCounts(d);
    }

    /**
     * Store counts (the stock-take screen in parts mode), once: the head office store counted and closed (one part
     * short, posted as an adjustment; one over, left for a recount), and the Tema store's count under way.
     */
    void storeCounts(DemoContext d) {
        if (orgs.has(d, "store_count")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " store counts");
        d.as("manager", () -> {
            List<PartsService.StoreView> open = parts.stores(null, true);
            if (open.isEmpty()) return;
            PartsService.StoreView head = open.stream().filter(x -> x.name().startsWith("Head")).findFirst().orElse(open.getFirst());
            PartsService.StoreView tema = open.stream().filter(x -> !x.id().equals(head.id())).findFirst().orElse(null);
            c.run("store count", () -> {
                StoreCountService.CountView v = storeCounts.create(new StoreCountService.NewCount(head.id(), "Year-end count", null));
                v = storeCounts.start(v.id(), new StoreCountService.Version(v.version()));
                List<StoreCountService.Count> lines = new ArrayList<>();
                UUID shortPart = null;
                UUID overPart = null;
                for (StoreCountService.LineView l : v.lines()) {
                    BigDecimal counted = l.expected();
                    if (shortPart == null && l.expected().compareTo(BigDecimal.ONE) >= 0) {
                        shortPart = l.partId();
                        counted = l.expected().subtract(BigDecimal.ONE);
                    } else if (overPart == null) {
                        overPart = l.partId();
                        counted = l.expected().add(BigDecimal.TWO);
                    }
                    lines.add(new StoreCountService.Count(l.partId(), counted));
                }
                if (lines.isEmpty()) return;
                v = storeCounts.record(v.id(), new StoreCountService.Counts(lines));
                v = storeCounts.finish(v.id(), new StoreCountService.Version(v.version()));
                List<StoreCountService.Ignore> ignore = overPart == null ? List.of()
                        : List.of(new StoreCountService.Ignore(overPart, "Probably booked to the wrong bin: recount next week"));
                storeCounts.close(v.id(), new StoreCountService.Close(v.version(), "One filter short after the year-end count", ignore, List.of()));
            });
            if (tema != null) {
                c.run("store count", () -> {
                    StoreCountService.CountView v = storeCounts.create(new StoreCountService.NewCount(tema.id(), null, null));
                    v = storeCounts.start(v.id(), new StoreCountService.Version(v.version()));
                    List<StoreCountService.Count> half = new ArrayList<>();
                    for (int i = 0; i < v.lines().size(); i += 2) half.add(new StoreCountService.Count(v.lines().get(i).partId(), v.lines().get(i).expected()));
                    if (!half.isEmpty()) storeCounts.record(v.id(), new StoreCountService.Counts(half));
                });
            }
        });
        c.report();
    }

    /** Work orders with a story: one in every status, with costs and approvals. */
    private void story(DemoContext d, DemoVolume.Counter c, Map<String, UUID> vendor) {
        // 1. closed: the air conditioner that stopped cooling, fixed by the technician with parts
        c.run("work order", () -> {
            AssetService.AssetView ac = d.named("Split air conditioner 3");
            UUID id = create(ac.id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.HIGH, "Not cooling", "Gas leak suspected", false, null);
            assign(d, id, "technician", null, false);
            workOrders.start(id, new WorkOrderService.Step(v(id), "On site"));
            costs.addLabour(id, new WorkOrderCostService.LabourIn(v(id), d.membership("technician"), new BigDecimal("3.5"), null, null,
                    AppTime.today(), "Leak found and sealed"));
            costs.addCost(id, new WorkOrderCostService.CostIn(v(id), WorkOrderCost.Kind.OTHER, "R410A gas refill", new BigDecimal("650"), "RCPT-881"));
            workOrders.complete(id, completion(v(id), Asset.Condition.GOOD, "Cooling again"));
            workOrders.close(id, new WorkOrderService.Step(v(id), "Checked by the office manager"));
        });
        // 2. in progress with a vendor, off site: the generator's overhaul
        c.run("work order", () -> {
            AssetService.AssetView gen = d.named("Diesel generator 60 kVA 1");
            UUID id = create(gen.id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.NORMAL, "Overhaul after 10,000 hours", null, false,
                    new BigDecimal("8500"));
            assign(d, id, null, vendor.get("power"), false);
            workOrders.start(id, new WorkOrderService.Step(v(id), "Vendor started"));
            costs.addCost(id, new WorkOrderCostService.CostIn(v(id), WorkOrderCost.Kind.VENDOR, "Overhaul deposit", new BigDecimal("4000"), "INV-PG-221"));
        });
        // 3. waiting for an Admin's approval: the pickup's bodywork after the collision
        c.run("work order", () -> {
            AssetService.AssetView pickup = d.named("Toyota Hilux pickup 2");
            UUID id = create(pickup.id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.HIGH, "Rear bumper and tail lights",
                    "After the yard collision (damage report)", false, new BigDecimal("12500"));
            workOrders.submitApproval(id, new WorkOrderService.Step(v(id), "Quote from Prime Fleet attached"));
        });
        // 4. on hold, waiting for a part
        c.run("work order", () -> {
            AssetService.AssetView printer = d.named("HP LaserJet printer 2");
            UUID id = create(printer.id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.LOW, "Paper jams", null, false, null);
            assign(d, id, "tema.technician", null, false);
            workOrders.start(id, new WorkOrderService.Step(v(id), null));
            workOrders.hold(id, new WorkOrderService.Hold(v(id), "Waiting for a fuser unit from the supplier"));
        });
        // 5. emergency, out of service, assigned
        c.run("work order", () -> {
            AssetService.AssetView cooker = d.named("Industrial cooker 1");
            UUID id = create(cooker.id(), WorkOrder.Type.EMERGENCY, WorkOrder.Priority.CRITICAL, "Gas smell near the burners",
                    "Kitchen closed until checked", true, null);
            assign(d, id, "technician", null, false);
        });
        // 6. an inspection, open, not assigned yet
        c.run("work order", () -> create(d.named("Library bookshelf 1").id(), WorkOrder.Type.INSPECTION, WorkOrder.Priority.LOW,
                "Check the shelves are fixed to the wall", null, false, null));
        // 7. cancelled
        c.run("work order", () -> {
            UUID id = create(d.named("Executive desk 2").id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.LOW, "Drawer lock stuck", null, false, null);
            workOrders.cancel(id, new WorkOrderService.Cancellation(v(id), "The key was found"));
        });
        // 8. completed (not closed yet): an improvement that adds to the asset's cost when closed
        c.run("work order", () -> {
            UUID id = create(d.named("Lab desktop computer 2").id(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.NORMAL,
                    "Upgrade to 32 GB and an SSD", "Extends its life by two years", false, null);
            assign(d, id, "technician", null, false);
            workOrders.start(id, new WorkOrderService.Step(v(id), null));
            costs.addCost(id, new WorkOrderCostService.CostIn(v(id), WorkOrderCost.Kind.OTHER, "32 GB RAM and 1 TB SSD", new BigDecimal("2400"), "INV-CG-7741"));
            workOrders.complete(id, new WorkOrderService.Completion(v(id), Asset.Condition.GOOD, false, null, "Upgraded", true, true, true));
        });
        // fault reports: new, converted to a work order, dismissed
        c.run("fault", () -> d.as("kumasi.officer", () -> faults.create(new FaultRequestService.NewFault(d.named("Microscope 3").id(),
                "The focus knob slips", true, WorkOrder.Priority.NORMAL, List.of(d.photo("Focus knob"))))));
        c.run("fault", () -> d.as("tema.storekeeper", () -> faults.create(new FaultRequestService.NewFault(d.named("HP LaserJet printer 1").id(),
                "Prints faint on the left side", true, WorkOrder.Priority.LOW, List.of()))));
        c.run("fault", () -> {
            FaultRequestService.FaultView f = d.as("teacher", () -> faults.create(new FaultRequestService.NewFault(d.named("Student desk 3").id(),
                    "A leg is loose and the desk wobbles", false, WorkOrder.Priority.NORMAL, List.of(d.photo("Loose leg")))));
            faults.convert(f.id(), new FaultRequestService.Convert(f.version(), WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.NORMAL,
                    "Fix the loose desk leg", null, false, null));
        });
        c.run("fault", () -> {
            FaultRequestService.FaultView f = d.as("kumasi.officer", () -> faults.create(new FaultRequestService.NewFault(d.named("Bunk bed 2").id(),
                    "Squeaks", true, WorkOrder.Priority.LOW, List.of())));
            faults.dismiss(f.id(), new FaultRequestService.Dismiss(f.version(), "Not a fault: tightened by hand"));
        });
    }

    // ---- the load-test organisations

    /** Plans on the busiest categories, the preventive work they open, and corrective work and faults on a share of the assets. */
    void volume(DemoContext d) {
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " maintenance");
        List<String> technicians = d.people.keySet().stream().filter(k -> k.startsWith("technician")).toList();
        d.as("manager", () -> {
            UUID vendorId = vendor(d, "City Repairs Ltd", "Joe Lamptey", "+233244909090", "jobs@cityrepairs.test");
            for (String[] p : List.of(new String[]{"GENERAL_BUSINESS", "COMPUTERS", "Laptop health check", "6"},
                    new String[]{"GENERAL_BUSINESS", "VEHICLES", "Vehicle service", "3"},
                    new String[]{"GENERAL_BUSINESS", "GENERATORS", "Generator service", "2"},
                    new String[]{"EDUCATION", "LABORATORY", "Lab equipment check", "12"})) {
                UUID category = category(d, p[0], p[1]);
                if (category == null) continue;
                c.run("plan", () -> plans.create(plan(p[2], MaintenancePlan.PlanType.PREVENTIVE, null, category, d.branch.get("head"), Integer.parseInt(p[3]),
                        null, null, MaintenancePlan.Rule.CALENDAR, AppTime.today().minusMonths(Integer.parseInt(p[3])).plusDays(5), null,
                        technicians.isEmpty() ? vendorId : null, technicians.isEmpty() ? null : d.membership(technicians.getFirst()),
                        List.of(task("Visual check"), task("Clean"), task("Test it works")), List.of())));
            }
        });
        c.run("scheduler", () -> scheduler.runAll(AppTime.today()));
        List<AssetService.AssetView> pool = new ArrayList<>(d.created);
        d.as("manager", () -> randomWork(d, c, pool, Math.max(10, pool.size() / 20), technicians));
        d.as("manager", () -> randomFaults(d, c, pool, Math.max(5, pool.size() / 40)));
        c.report();
    }

    /** Corrective and inspection work spread over every status, with labour and costs. */
    private void randomWork(DemoContext d, DemoVolume.Counter c, List<AssetService.AssetView> pool, int count, List<String> technicians) {
        if (technicians.isEmpty() || pool.isEmpty()) return;
        String[] titles = {"Not powering on", "Strange noise", "Overheating", "Broken handle", "Leaking", "Screen flickers", "Loose fitting",
                "Battery does not hold charge", "Slow and freezing", "Worn parts to replace"};
        for (int i = 0; i < count; i++) {
            AssetService.AssetView a = pool.get(d.random.nextInt(pool.size()));
            int k = i;
            String tech = technicians.get(k % technicians.size());
            c.run("work order", () -> {
                WorkOrder.Type type = k % 6 == 0 ? WorkOrder.Type.INSPECTION : WorkOrder.Type.CORRECTIVE;
                WorkOrder.Priority priority = WorkOrder.Priority.values()[k % WorkOrder.Priority.values().length];
                UUID id = create(a.id(), type, priority, titles[k % titles.length], null, k % 9 == 0, null);
                int stage = k % 7;
                if (stage == 0) return;
                assign(d, id, tech, null, false);
                if (stage == 1) return;
                workOrders.start(id, new WorkOrderService.Step(v(id), null));
                costs.addLabour(id, new WorkOrderCostService.LabourIn(v(id), d.membership(tech), BigDecimal.valueOf(1 + k % 6), new BigDecimal("40"),
                        null, AppTime.today().minusDays(k % 10), null));
                if (stage == 2) return;
                if (stage == 3) {
                    workOrders.hold(id, new WorkOrderService.Hold(v(id), "Waiting for parts"));
                    return;
                }
                if (k % 3 == 0) costs.addCost(id, new WorkOrderCostService.CostIn(v(id), WorkOrderCost.Kind.OTHER, "Replacement part bought locally",
                        BigDecimal.valueOf(80L + (k * 53L) % 900), "RCPT-" + (4000 + k)));
                workOrders.complete(id, completion(v(id), k % 5 == 0 ? Asset.Condition.FAIR : Asset.Condition.GOOD, "Fixed"));
                if (stage >= 5) workOrders.close(id, new WorkOrderService.Step(v(id), null));
            });
        }
    }

    private void randomFaults(DemoContext d, DemoVolume.Counter c, List<AssetService.AssetView> pool, int count) {
        String[] what = {"Making a grinding noise", "Does not start", "Cracked casing", "Display is dim", "Door does not close", "Smells of burning"};
        List<String> reporters = d.people.keySet().stream().filter(k -> !k.startsWith("viewer") && !k.equals("teacher") && !k.equals("ho.nurse")).toList();
        for (int i = 0; i < count; i++) {
            AssetService.AssetView a = pool.get(d.random.nextInt(pool.size()));
            int k = i;
            c.run("fault", () -> {
                FaultRequestService.FaultView f = faults.create(new FaultRequestService.NewFault(a.id(), what[k % what.length], k % 3 != 0,
                        WorkOrder.Priority.values()[k % 4], List.of()));
                if (k % 4 == 1) {
                    faults.convert(f.id(), new FaultRequestService.Convert(f.version(), WorkOrder.Type.CORRECTIVE, null, null, null, false, null));
                } else if (k % 4 == 2) {
                    faults.dismiss(f.id(), new FaultRequestService.Dismiss(f.version(), "Working as it should"));
                }
            });
        }
        if (reporters.isEmpty()) log.debug("no reporters");
    }

    // ---- set-up

    /** Number fields used as meters: kilometres on the vehicles, running hours on the generators. */
    private void meterFields(DemoContext d, DemoVolume.Counter c) {
        UUID vehicles = category(d, "GENERAL_BUSINESS", "VEHICLES");
        UUID generators = category(d, "GENERAL_BUSINESS", "GENERATORS");
        if (vehicles != null) c.run("meter field", () -> categoryAdmin.createField(new CategoryAdminService.NewField("GENERAL_BUSINESS", ODOMETER,
                "Odometer", FieldType.DECIMAL, false, List.of(), "km", JsonNodeFactory.instance.objectNode().put("min", 0), "Read at each service",
                500, List.of(vehicles))));
        if (generators != null) c.run("meter field", () -> categoryAdmin.createField(new CategoryAdminService.NewField("GENERAL_BUSINESS", RUNNING_HOURS,
                "Running hours", FieldType.DECIMAL, false, List.of(), "h", JsonNodeFactory.instance.objectNode().put("min", 0), "From the hour meter",
                510, List.of(generators))));
    }

    /** Readings over the last months: a pickup due for its service, the generator well past its hours. */
    private void meterReadings(DemoContext d, DemoVolume.Counter c) {
        Object[][] series = {{"Toyota Hilux pickup 1", ODOMETER, 61200, 1450}, {"Toyota Hilux pickup 2", ODOMETER, 48800, 1900},
                {"Diesel generator 60 kVA 1", RUNNING_HOURS, 9870, 42}};
        for (Object[] s : series) {
            c.run("meter reading", () -> {
                UUID asset = d.named((String) s[0]).id();
                for (int m = 5; m >= 0; m--) {
                    BigDecimal value = BigDecimal.valueOf((int) s[2] + (long) (5 - m) * (int) s[3]);
                    meters.add(asset, new MeterReadingService.ReadingIn((String) s[1], value, OffsetDateTime.now().minusDays(m * 30L + 1),
                            false, null, MeterReading.Source.WEB));
                }
            });
        }
    }

    /** Two stores, the common spare parts with their levels, and stock received; one part below its minimum. */
    private Map<String, UUID> stores(DemoContext d, DemoVolume.Counter c, UUID fleetVendor) {
        Map<String, UUID> out = new HashMap<>();
        Map<String, UUID> store = new HashMap<>();
        c.run("store", () -> store.put("tema", parts.createStore(new PartsService.StoreIn(null, "Tema Spares Store", d.branch.get("tema"),
                d.room.get("tema.workshop"), null, true)).id()));
        c.run("store", () -> store.put("head", parts.createStore(new PartsService.StoreIn(null, "Head Office Store", d.branch.get("head"),
                d.room.get("hq.store"), null, true)).id()));
        Object[][] catalogue = {{"oil", "OF-2KD", "Engine oil filter (Hilux)", "each", "Vehicle", 85, 12, 4}, {"air", "AF-2KD", "Air filter (Hilux)", "each", "Vehicle", 120, 6, 3},
                {"pads", "BP-HLX", "Brake pads (set)", "set", "Vehicle", 420, 1, 2}, {"fuel", "FF-PK60", "Fuel filter (Perkins)", "each", "Generator", 140, 5, 2},
                {"toner", "TN-26A", "Toner cartridge 26A", "each", "Printer", 690, 8, 3}, {"gas", "R410A", "R410A refrigerant (kg)", "kg", "Air conditioning", 95, 20, 5},
                {"bulb", "MB-20W", "Microscope halogen bulb", "each", "Laboratory", 60, 10, 4}};
        for (Object[] p : catalogue) {
            c.run("part", () -> {
                PartsService.PartView pv = parts.createPart(new PartsService.PartIn(null, (String) p[1], (String) p[2], (String) p[3], (String) p[4],
                        null, "Vehicle".equals(p[4]) ? fleetVendor : null, null, true));
                out.put((String) p[0], pv.id());
                UUID s = "Laboratory".equals(p[4]) || "Printer".equals(p[4]) ? store.get("head") : store.get("tema");
                if (s == null) return;
                parts.setLevels(pv.id(), new PartsService.Levels(0L, s, BigDecimal.valueOf((int) p[7]), BigDecimal.valueOf((int) p[7] + 2)));
                parts.move(new PartsService.MovementIn(PartsService.MovementKind.RECEIVE, pv.id(), s, null, BigDecimal.valueOf((int) p[6]),
                        BigDecimal.valueOf((int) p[5]), "GRN-" + p[1], "Opening stock"));
            });
        }
        return out;
    }

    private UUID vendor(DemoContext d, String name, String contact, String phone, String email) {
        return thirdParties.create(new ThirdPartyService.ThirdPartyInput(name, ThirdParty.Type.VENDOR_REPAIRER, contact, phone, email, null,
                "Demo vendor", null)).id();
    }

    private static UUID category(DemoContext d, String sector, String code) {
        try {
            return d.leaves(sector).stream().filter(x -> x.code().equals(code)).map(CategoryService.CategoryView::id).findFirst().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- small helpers

    private UUID create(UUID assetId, WorkOrder.Type type, WorkOrder.Priority priority, String title, String description, boolean outOfService,
                        BigDecimal estimate) {
        return workOrders.create(new WorkOrderService.NewWorkOrder(assetId, type, priority, title, description, outOfService, estimate, null))
                .workOrder().id();
    }

    private void assign(DemoContext d, UUID id, String technician, UUID vendorId, boolean offsite) {
        workOrders.assign(id, new WorkOrderService.Assignment(v(id), technician == null ? null : d.membership(technician), vendorId, null,
                offsite, null, null));
    }

    private long v(UUID id) {
        return workOrders.get(id).workOrder().version();
    }

    private static WorkOrderService.Completion completion(long version, Asset.Condition condition, String note) {
        return new WorkOrderService.Completion(version, condition, false, null, note, false, true, true);
    }

    private static MaintenancePlanService.TaskIn task(String text) {
        return new MaintenancePlanService.TaskIn(text, MaintenancePlanTask.Kind.CHECK, null, false);
    }

    private static MaintenancePlanService.TaskIn value(String text, String unit) {
        return new MaintenancePlanService.TaskIn(text, MaintenancePlanTask.Kind.VALUE, unit, false);
    }

    private static MaintenancePlanService.PlanIn plan(String name, MaintenancePlan.PlanType type, UUID assetId, UUID categoryId, UUID branchId,
                                                      Integer months, String meterKey, BigDecimal meterInterval, MaintenancePlan.Rule rule,
                                                      java.time.LocalDate anchor, BigDecimal leadMeter, UUID vendorId, UUID assignee,
                                                      List<MaintenancePlanService.TaskIn> tasks, List<MaintenancePlanService.ExpectedPart> expected) {
        return plan(name, type, assetId, categoryId, branchId, months, meterKey, meterInterval, rule, anchor, leadMeter, vendorId, assignee, tasks,
                expected, false);
    }

    private static MaintenancePlanService.PlanIn plan(String name, MaintenancePlan.PlanType type, UUID assetId, UUID categoryId, UUID branchId,
                                                      Integer months, String meterKey, BigDecimal meterInterval, MaintenancePlan.Rule rule,
                                                      java.time.LocalDate anchor, BigDecimal leadMeter, UUID vendorId, UUID assignee,
                                                      List<MaintenancePlanService.TaskIn> tasks, List<MaintenancePlanService.ExpectedPart> expected,
                                                      boolean monthlyFirst) {
        return new MaintenancePlanService.PlanIn(name, type, assetId, categoryId, branchId, months, months == null ? null : MaintenancePlan.CalendarUnit.MONTH,
                meterKey, meterInterval, rule, MaintenancePlan.Basis.FLOATING, anchor, 14, leadMeter, WorkOrder.Priority.NORMAL, assignee, vendorId,
                expected, List.of(), "Demo plan" + (monthlyFirst ? " on one asset" : ""), tasks);
    }
}
