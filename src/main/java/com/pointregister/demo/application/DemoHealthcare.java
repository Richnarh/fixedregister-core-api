package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.maintenance.application.MaintenanceRules;
import com.pointregister.maintenance.application.ServiceContractService;
import com.pointregister.maintenance.application.WorkOrderService;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.movement.domain.ThirdParty;
import com.pointregister.utils.AppTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.*;

/**
 * The Healthcare pilot's own features (Phase 9): its devices put in departments with calibration due dates, three
 * biomedical vendors (two under contract with response targets), two months of breakdowns repaired by them (some late,
 * two devices still down) and calibrations with their certificates; so uptime by department, the calibration schedule
 * and vendor service levels have something to show. Once (when it has no service contract yet).
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoHealthcare {
    private static final String[] DEPARTMENTS = {"Outpatients", "Emergency", "Theatre", "ICU", "Maternity", "Paediatrics", "Laboratory",
            "Radiology", "Wards"};

    private final DemoOrganisations orgs;
    private final AssetService assets;
    private final ThirdPartyService thirdParties;
    private final ServiceContractService contracts;
    private final WorkOrderService workOrders;

    DemoHealthcare(DemoOrganisations orgs, AssetService assets, ThirdPartyService thirdParties, ServiceContractService contracts,
                   WorkOrderService workOrders) {
        this.orgs = orgs;
        this.assets = assets;
        this.thirdParties = thirdParties;
        this.contracts = contracts;
        this.workOrders = workOrders;
    }

    void build(String pilotName) {
        DemoContext d = orgs.context(pilotName + " (Healthcare pilot)", "@healthcare.pilot.test", 9000L + "HEALTHCARE".hashCode());
        if (!orgs.exists(d.email("owner"))) return;
        orgs.load(d, Map.of(), Map.of());
        if (orgs.has(d, "service_contract")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " healthcare");
        Random r = d.random;
        List<AssetService.AssetView> devices = d.created.stream().filter(a -> "HEALTHCARE".equals(a.sectorCode())).toList();
        List<UUID> ids = new ArrayList<>();
        d.as("owner", () -> {
            // departments, criticality and calibration due dates (some overdue, some this month)
            for (int i = 0; i < devices.size(); i++) {
                AssetService.AssetView a = devices.get(i);
                int k = i;
                c.run("department", () -> {
                    AssetService.AssetView now = assets.get(a.id());
                    ObjectNode attrs = now.attributes() == null ? tools.jackson.databind.node.JsonNodeFactory.instance.objectNode()
                            : ((ObjectNode) now.attributes()).deepCopy();
                    attrs.put("department", DEPARTMENTS[k % DEPARTMENTS.length]);
                    if (attrs.has("criticality")) attrs.put("criticality", new String[]{"Life support", "High", "Medium", "Low"}[k % 4]);
                    if (attrs.has("calibration_due")) attrs.put("calibration_due", AppTime.today().plusDays(k * 23L % 400 - 40).toString());
                    assets.update(a.id(), new AssetService.AssetChange(now.version(), null, null, null, null, null, null, null, null, null, null,
                            null, null, null, null, null, null, attrs, null));
                });
                ids.add(a.id());
            }
            Map<String, UUID> vendors = new LinkedHashMap<>();
            String[][] names = {{"Accra Biomedical Engineering", "Kwesi Appiah", "+233302771100"},
                    {"MedTech Services Ghana", "Afua Sarpong", "+233302662200"}, {"ColdLink Refrigeration", "Yaw Donkor", "+233302553300"}};
            for (String[] n : names) {
                c.run("vendor", () -> vendors.put(n[0], thirdParties.create(new ThirdPartyService.ThirdPartyInput(n[0], ThirdParty.Type.VENDOR_REPAIRER,
                        n[1], n[2], null, null, "Demo vendor", null)).id()));
            }
            List<UUID> vendorIds = List.copyOf(vendors.values());
            if (vendorIds.size() < 2 || ids.isEmpty()) {
                c.report();
                return;
            }
            List<UUID> half = ids.subList(0, ids.size() / 2);
            List<UUID> rest = ids.subList(ids.size() / 2, ids.size());
            c.run("contract", () -> contracts.create(new ServiceContractService.ContractIn(null, vendorIds.get(0), "BME-2026-01",
                    new ServiceContractService.ScopeIn(List.copyOf(half), List.of(), List.of()), AppTime.today().minusMonths(5),
                    AppTime.today().plusMonths(7), new BigDecimal("96000"), "GHS", "Quarterly in advance", 4,
                    Map.of(WorkOrder.Priority.CRITICAL, new MaintenanceRules.Target(2, 12), WorkOrder.Priority.HIGH, new MaintenanceRules.Target(4, 24)),
                    true, "Planned maintenance and repairs of the medical equipment", true)));
            c.run("contract", () -> contracts.create(new ServiceContractService.ContractIn(null, vendorIds.get(1), "MTS-2026-07",
                    new ServiceContractService.ScopeIn(List.copyOf(rest), List.of(), List.of()), AppTime.today().minusMonths(10),
                    AppTime.today().plusDays(45), new BigDecimal("54000"), "GHS", "Monthly", 2,
                    Map.of(WorkOrder.Priority.HIGH, new MaintenanceRules.Target(8, 48)), false, "Repairs, parts charged", true)));
            // two months of breakdowns, each repaired by a vendor in a few hours to three days
            for (int i = 0; i < Math.min(200, ids.size() * 2); i++) {
                UUID asset = ids.get((i * 7) % ids.size());
                UUID vendor = vendorIds.get(i % vendorIds.size());
                int opened = 30 + r.nextInt(1400);
                int repair = 2 + r.nextInt(i % 4 == 0 ? 70 : 20);
                WorkOrder.Priority priority = i % 3 == 0 ? WorkOrder.Priority.CRITICAL : WorkOrder.Priority.HIGH;
                c.run("repair", () -> {
                    UUID w = create(asset, WorkOrder.Type.CORRECTIVE, priority, new String[]{"Alarm does not sound", "Will not power on",
                            "Display flickers", "Error code on start-up", "Battery does not hold charge", "Leaking"}[r.nextInt(6)], true);
                    assign(w, vendor);
                    workOrders.start(w, new WorkOrderService.Step(v(w), "Engineer on site"));
                    workOrders.complete(w, new WorkOrderService.Completion(v(w), Asset.Condition.GOOD, false, null, "Repaired and tested", false, true, true));
                    orgs.backdateWork(d, w, opened, Math.max(0, opened - repair));
                });
            }
            // two devices still down, waiting for the vendor
            for (int i = 0; i < Math.min(4, ids.size()); i++) {
                UUID asset = ids.get(ids.size() - 1 - i);
                int k = i;
                c.run("open repair", () -> {
                    UUID w = create(asset, WorkOrder.Type.CORRECTIVE, WorkOrder.Priority.HIGH, new String[]{"Compressor failed", "Probe damaged", "Tube cracked", "Board fault"}[k], true);
                    assign(w, vendorIds.get(k % vendorIds.size()));
                    orgs.backdateWork(d, w, 6 + k * 30, null);
                });
            }
            // calibrations done with their certificates
            for (int i = 0; i < Math.min(80, (ids.size() + 1) / 2); i++) {
                UUID asset = ids.get((i * 2 + 1) % ids.size());
                int opened = 48 + r.nextInt(1300);
                c.run("calibration", () -> {
                    UUID w = create(asset, WorkOrder.Type.CALIBRATION, WorkOrder.Priority.NORMAL, "Annual calibration", false);
                    workOrders.attach(w, new WorkOrderService.Evidence(List.of(d.document("Calibration certificate"))));
                    assign(w, vendorIds.get(0));
                    workOrders.start(w, new WorkOrderService.Step(v(w), null));
                    workOrders.complete(w, new WorkOrderService.Completion(v(w), Asset.Condition.GOOD, false, null, "Within tolerance", false, true, true));
                    orgs.backdateWork(d, w, opened, opened - 3);
                });
            }
        });
        c.report();
    }

    private UUID create(UUID asset, WorkOrder.Type type, WorkOrder.Priority priority, String title, boolean outOfService) {
        return workOrders.create(new WorkOrderService.NewWorkOrder(asset, type, priority, title, null, outOfService, null, null)).workOrder().id();
    }

    private void assign(UUID id, UUID vendor) {
        workOrders.assign(id, new WorkOrderService.Assignment(v(id), null, vendor, null, false, null, null));
    }

    private long v(UUID id) {
        return workOrders.get(id).workOrder().version();
    }
}
