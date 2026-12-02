package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Healthcare pack's features, end to end (Phase 9): uptime by department from the devices' downtime; the calibration
 * schedule from the devices' due dates and their calibration work orders with the certificate; vendor service levels
 * from the vendors' work orders; the features off for an organisation without the pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HealthcareFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_healthcare_flow");
    }

    Member owner;
    Member elsewhere;
    String head;
    String ventilator;
    String monitor;
    String analyser;
    String vendor;

    @Test
    @Order(1)
    void aClinicWithDevicesInDepartments() {
        owner = signUp("Healthcare Flow Clinic", "owner@healthflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'HEALTHCARE')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("HEALTHCARE"))));
        String north = id(ok(api.post("/branches", owner.token(), Map.of("name", "North clinic", "type", "BRANCH", "parentId", head))));
        elsewhere = invite(owner, "north@healthflow.test", "ASSET_MANAGER", north, List.of(north));
        ventilator = asset(owner, category(owner, "HEALTHCARE", "LIFE_SUPPORT"), head, "Hamilton C3 ventilator", "180000", "2024-03-01", 96,
                Map.of("department", "ICU", "calibration_due", LocalDate.now().minusDays(4).toString())).path("id").asString();
        monitor = asset(owner, category(owner, "HEALTHCARE", "PATIENT_MONITORING"), head, "Mindray patient monitor", "25000", "2025-01-10", 84,
                Map.of("department", "Emergency", "calibration_due", LocalDate.now().plusDays(12).toString())).path("id").asString();
        analyser = asset(owner, category(owner, "HEALTHCARE", "LABORATORY"), head, "Sysmex haematology analyser", "95000", "2023-06-01", 96,
                Map.of("department", "Laboratory")).path("id").asString();
        vendor = id(ok(api.post("/third-parties", owner.token(), Map.of("name", "MedTech Services", "type", "VENDOR_REPAIRER"))));
        ok(api.post("/service-contracts", owner.token(), Map.of("vendorId", vendor, "number", "MED-1",
                "scope", Map.of("assetIds", List.of(ventilator, monitor)), "startDate", LocalDate.now().minusMonths(2).toString(),
                "endDate", LocalDate.now().plusMonths(10).toString(), "value", 24000, "currency", "GHS", "visitsPerYear", 4)));
    }

    @Test
    @Order(2)
    void uptimeByDepartment() {
        // the ventilator broke down and was repaired by the vendor; the monitor is still out of service
        String repair = workOrder(ventilator, "CORRECTIVE", "Alarm fails", true);
        assign(repair);
        ok(api.post("/work-orders/" + repair + "/start", owner.token(), Map.of("version", wo(repair), "note", "On site")));
        ok(api.post("/work-orders/" + repair + "/complete", owner.token(), Map.of("version", wo(repair), "conditionAfter", "GOOD",
                "doneOnSite", true, "returnToService", true, "note", "Alarm board replaced")));
        String open = workOrder(monitor, "CORRECTIVE", "Screen dark", true);
        assign(open);
        JsonNode u = ok(api.get("/healthcare/uptime", owner.token())).data();
        assertThat(u.path("deviceCount").asInt()).isEqualTo(3);
        JsonNode icu = department(u, "ICU");
        assertThat(icu.path("devices").asInt()).isEqualTo(1);
        assertThat(icu.path("events").asInt()).isEqualTo(1);
        assertThat(icu.path("downNow").asInt()).isZero();
        assertThat(department(u, "Emergency").path("downNow").asInt()).isEqualTo(1);
        assertThat(department(u, "Laboratory").path("uptime").asDouble()).isEqualTo(100.0);
        assertThat(u.path("devices").toString()).contains(ventilator).contains(monitor).doesNotContain(analyser);
        JsonNode lab = ok(api.get("/healthcare/uptime?department=Laboratory", owner.token())).data();
        assertThat(lab.path("devices").size()).isEqualTo(1);
        assertThat(api.get("/healthcare/uptime?from=2026-06-01&to=2026-01-01", owner.token()).error()).isEqualTo("DATES_INVALID");
    }

    @Test
    @Order(3)
    void theCalibrationSchedule() {
        JsonNode c = ok(api.get("/healthcare/calibration", owner.token())).data();
        assertThat(c.path("overdue").asInt()).isEqualTo(1);
        assertThat(c.path("dueSoon").asInt()).isEqualTo(1);
        assertThat(c.path("notPlanned").asInt()).isEqualTo(1);
        // soonest due first: the ventilator, from its Calibration due field
        JsonNode first = c.path("devices").get(0);
        assertThat(first.path("assetId").asString()).isEqualTo(ventilator);
        assertThat(first.path("state").asString()).isEqualTo("OVERDUE");
        assertThat(first.path("dueFrom").asString()).isEqualTo("FIELD");
        assertThat(first.path("daysLeft").asInt()).isEqualTo(-4);
        // the analyser is calibrated by the vendor, with its certificate
        String cal = workOrder(analyser, "CALIBRATION", "Annual calibration", false);
        ok(api.post("/work-orders/" + cal + "/media", owner.token(), Map.of("mediaIds", List.of(document(owner)))));
        assign(cal);
        ok(api.post("/work-orders/" + cal + "/start", owner.token(), Map.of("version", wo(cal), "note", "Calibrating")));
        ok(api.post("/work-orders/" + cal + "/complete", owner.token(), Map.of("version", wo(cal), "conditionAfter", "GOOD",
                "doneOnSite", true, "returnToService", true, "note", "Within tolerance")));
        JsonNode done = line(ok(api.get("/healthcare/calibration?department=Laboratory", owner.token())).data(), analyser);
        assertThat(done.path("lastCalibrated").asString()).isEqualTo(LocalDate.now().toString());
        assertThat(done.path("lastWorkOrderNumber").asString()).isNotBlank();
        assertThat(done.path("certificateMediaId").asString()).isNotBlank();
        assertThat(ok(api.get("/healthcare/calibration?state=OVERDUE", owner.token())).data().path("devices").size()).isEqualTo(1);
        JsonNode soon = ok(api.get("/healthcare/calibration?dueWithin=30", owner.token())).data();
        assertThat(soon.path("devices").size()).isEqualTo(2);
        // the counts follow the filter: the analyser (not planned) is left out
        assertThat(soon.path("notPlanned").asInt()).isZero();
        assertThat(soon.path("overdue").asInt() + soon.path("dueSoon").asInt()).isEqualTo(2);
        JsonNode departments = ok(api.get("/healthcare/departments", owner.token())).data();
        assertThat(departments.toString()).contains("\"department\":\"ICU\"").contains("Laboratory").contains("Emergency");
    }

    @Test
    @Order(4)
    void vendorServiceLevels() {
        JsonNode v = ok(api.get("/healthcare/vendors", owner.token())).data().path("vendors");
        assertThat(v.size()).isEqualTo(1);
        JsonNode med = v.get(0);
        assertThat(med.path("vendorName").asString()).isEqualTo("MedTech Services");
        assertThat(med.path("activeContracts").asInt()).isEqualTo(1);
        assertThat(med.path("workOrders").asInt()).isEqualTo(3);
        assertThat(med.path("open").asInt()).isEqualTo(1);
        assertThat(med.path("responseMet").asLong()).isEqualTo(2);
        assertThat(med.path("resolutionRate").asDouble()).isEqualTo(100.0);
        JsonNode list = ok(api.get("/healthcare/vendors/work-orders?vendorId=" + vendor, owner.token())).data();
        assertThat(list.path("count").asLong()).isEqualTo(3);
        assertThat(api.get("/healthcare/vendors/work-orders", owner.token()).error()).isEqualTo("VENDOR_REQUIRED");
    }

    @Test
    @Order(5)
    void theGateTheSwitcherAndReach() {
        assertThat(ok(api.get("/healthcare/uptime?sector=HEALTHCARE", owner.token())).data().path("deviceCount").asInt()).isEqualTo(3);
        Member plain = signUp("Plain Health Ltd", "owner@plainhealth.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.get("/healthcare/uptime", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/healthcare/calibration", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/healthcare/vendors", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        // an asset manager of the north clinic sees none of the head office's devices
        assertThat(ok(api.get("/healthcare/uptime", elsewhere.token())).data().path("deviceCount").asInt()).isZero();
        assertThat(ok(api.get("/healthcare/calibration", elsewhere.token())).data().path("devices").size()).isZero();
        // nor the head office's vendor: its contract covers no device the north clinic reaches
        assertThat(ok(api.get("/healthcare/vendors", elsewhere.token())).data().path("vendors").toString()).doesNotContain("MedTech");
        assertThat(ok(api.get("/healthcare/vendors?sector=GENERAL_BUSINESS", owner.token())).data().path("vendors").size()).isZero();
    }

    private String workOrder(String asset, String type, String title, boolean outOfService) {
        return ok(api.post("/work-orders", owner.token(), Map.of("assetId", asset, "type", type, "priority", "HIGH", "title", title,
                "outOfService", outOfService))).data().path("workOrder").path("id").asString();
    }

    private void assign(String workOrder) {
        ok(api.post("/work-orders/" + workOrder + "/assign", owner.token(), Map.of("version", wo(workOrder), "vendorId", vendor)));
    }

    private long wo(String id) {
        return ok(api.get("/work-orders/" + id, owner.token())).data().path("workOrder").path("version").asLong();
    }

    private static JsonNode department(JsonNode uptime, String name) {
        for (JsonNode d : uptime.path("departments")) if (name.equals(d.path("department").asString())) return d;
        throw new AssertionError("No department " + name + " in " + uptime);
    }

    private static JsonNode line(JsonNode calibration, String asset) {
        for (JsonNode d : calibration.path("devices")) if (asset.equals(d.path("assetId").asString())) return d;
        throw new AssertionError("No device " + asset + " in " + calibration);
    }
}
