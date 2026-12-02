package com.pointregister;

import com.pointregister.support.ApiClient;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Maintenance, end to end (Phase 6) with notifications and reminders (Phase 7 Part B): a meter and its readings, a
 * plan and its schedule, a vendor and its contract, a parts store with stock received, a corrective work order taken
 * out of service, assigned, started, costed (labour at the technician's rate, parts issued from the store, other
 * costs), completed and closed; a work order over the approval rule approved by an Admin; a fault reported by a field
 * officer and converted; a store count with a difference posted as an adjustment; the reports; and the technician's
 * notices and the reminder rules.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MaintenanceFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_maintenance_flow");
    }

    Member owner;
    Member admin;
    Member technician;
    Member officer;
    String head;
    String generator;
    String generators;
    String vendor;
    String store;
    String part;

    @Test
    @Order(1)
    void anOrganisationWithAGeneratorAndItsPeople() {
        owner = signUp("Maintenance Flow Ltd", "owner@maint.test");
        head = owner.homeBranchId();
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        admin = invite(owner, "admin@maint.test", "ADMIN", head, List.of());
        technician = invite(owner, "tech@maint.test", "TECHNICIAN", head, List.of());
        officer = invite(owner, "officer@maint.test", "FIELD_OFFICER", head, List.of(head));
        generators = category(owner, "GENERAL_BUSINESS", "GENERATORS");
        generator = asset(owner, generators, head, "Perkins 60 kVA", "52000", "2024-01-15", 120).path("id").asString();
    }

    @Test
    @Order(2)
    void aMeterAndItsReadings() {
        ok(api.post("/fields", owner.token(), Map.of("sectorCode", "GENERAL_BUSINESS", "key", "running_hours", "label", "Running hours",
                "type", "DECIMAL", "required", false, "unit", "h", "categoryIds", List.of(generators))));
        ok(api.post("/assets/" + generator + "/meter-readings", owner.token(), Map.of("fieldKey", "running_hours", "value", 1200, "source", "WEB")));
        ok(api.post("/assets/" + generator + "/meter-readings", owner.token(), Map.of("fieldKey", "running_hours", "value", 1450, "source", "WEB")));
        // a reading below the last one is refused unless it is a reset
        assertThat(api.post("/assets/" + generator + "/meter-readings", owner.token(), Map.of("fieldKey", "running_hours", "value", 900,
                "source", "WEB")).status()).isEqualTo(409);
        assertThat(ok(api.get("/assets/" + generator + "/meter-readings?fieldKey=running_hours", owner.token())).data().path("pageResult").size())
                .isEqualTo(2);
    }

    @Test
    @Order(3)
    void aPlanWithItsScheduleAndAVendorContract() {
        JsonNode plan = ok(api.post("/maintenance-plans", owner.token(), map("name", "Monthly generator check", "planType", "PREVENTIVE",
                "assetId", generator, "calendarInterval", 1, "calendarUnit", "MONTH", "rule", "CALENDAR", "basis", "FLOATING",
                "anchorDate", LocalDate.now().minusDays(20).toString(), "leadDays", 7, "priority", "NORMAL",
                "tasks", List.of(Map.of("text", "Check the oil", "kind", "CHECK"), Map.of("text", "Battery voltage", "kind", "VALUE", "unit", "V")))))
                .data();
        assertThat(plan.path("tasks").size()).isEqualTo(2);
        JsonNode due = ok(api.get("/maintenance-plans/" + plan.path("id").asString() + "/schedule?from=" + LocalDate.now() + "&to="
                + LocalDate.now().plusMonths(6), owner.token())).data();
        assertThat(due.size()).isGreaterThan(0);
        vendor = id(ok(api.post("/third-parties", owner.token(), Map.of("name", "PowerGen Services", "type", "VENDOR_REPAIRER"))));
        JsonNode contract = ok(api.post("/service-contracts", owner.token(), Map.of("vendorId", vendor, "number", "GEN-1",
                "scope", Map.of("assetIds", List.of(generator)), "startDate", LocalDate.now().minusMonths(1).toString(),
                "endDate", LocalDate.now().plusMonths(11).toString(), "value", 9600, "currency", "GHS", "visitsPerYear", 4))).data();
        assertThat(contract.path("active").asBoolean()).isTrue();
        assertThat(ok(api.get("/service-contracts?assetId=" + generator, owner.token())).data().toString()).contains("GEN-1");
    }

    @Test
    @Order(4)
    void aStoreWithPartsInStock() {
        store = id(ok(api.post("/stores", owner.token(), Map.of("name", "Head office store", "branchId", head))));
        part = id(ok(api.post("/parts", owner.token(), Map.of("partNumber", "FF-PK60", "name", "Fuel filter", "unit", "each", "category", "Generator"))));
        ok(api.post("/part-movements", owner.token(), Map.of("kind", "RECEIVE", "partId", part, "storeId", store, "quantity", 10,
                "unitCost", 50, "reference", "GRN-1")));
        JsonNode stock = ok(api.get("/parts/" + part + "/stock", owner.token())).data();
        assertThat(stock.get(0).path("quantity").decimalValue()).isEqualByComparingTo("10");
        ok(api.patch("/parts/" + part + "/stock", owner.token(), Map.of("version", stock.get(0).path("version").asLong(), "storeId", store,
                "minLevel", 2, "reorderLevel", 4)));
        ok(api.put("/maintenance/labour-rates/" + technician.membershipId(), owner.token(), Map.of("rate", 40)));
    }

    @Test
    @Order(5)
    void aCorrectiveWorkOrderFromStartToClose() {
        JsonNode w = ok(api.post("/work-orders", owner.token(), Map.of("assetId", generator, "type", "CORRECTIVE", "priority", "HIGH",
                "title", "Does not start", "outOfService", true))).data().path("workOrder");
        String id = w.path("id").asString();
        assertThat(ok(api.get("/assets/" + generator, owner.token())).data().path("status").asString()).isEqualTo("UNDER_REPAIR");
        ok(api.post("/work-orders/" + id + "/assign", owner.token(), Map.of("version", wo(id), "assigneeMembershipId", technician.membershipId())));
        // the technician hears of it
        assertThat(ok(api.get("/notifications/unread-count", technician.token())).data().toString()).doesNotContain("\"count\":0");
        ok(api.post("/work-orders/" + id + "/start", technician.token(), Map.of("version", wo(id), "note", "On site")));
        ok(api.post("/work-orders/" + id + "/labour", technician.token(), Map.of("version", wo(id), "membershipId", technician.membershipId(),
                "hours", 2, "workDate", LocalDate.now().toString())));
        ok(api.post("/work-orders/" + id + "/parts", technician.token(), Map.of("version", wo(id), "action", "ISSUE", "partId", part,
                "storeId", store, "quantity", 2)));
        ok(api.post("/work-orders/" + id + "/costs", technician.token(), Map.of("version", wo(id), "kind", "OTHER",
                "description", "Battery charge", "amount", 30)));
        // parts are issued from a store, never typed in as a cost
        assertThat(api.post("/work-orders/" + id + "/costs", technician.token(), Map.of("version", wo(id), "kind", "PARTS",
                "description", "Filter", "amount", 50)).status()).isEqualTo(400);
        JsonNode costs = ok(api.get("/work-orders/" + id + "/costs", owner.token())).data();
        assertThat(costs.path("labour").decimalValue()).isEqualByComparingTo("80");
        assertThat(costs.path("parts").decimalValue()).isEqualByComparingTo("100");
        assertThat(costs.path("total").decimalValue()).isEqualByComparingTo("210");
        ok(api.post("/work-orders/" + id + "/complete", technician.token(), Map.of("version", wo(id), "conditionAfter", "GOOD",
                "doneOnSite", true, "returnToService", true, "note", "Starter motor cleaned")));
        JsonNode closed = ok(api.post("/work-orders/" + id + "/close", owner.token(), Map.of("version", wo(id)))).data().path("workOrder");
        assertThat(closed.path("status").asString()).isEqualTo("CLOSED");
        assertThat(ok(api.get("/assets/" + generator, owner.token())).data().path("status").asString()).isEqualTo("IN_USE");
        JsonNode stock = ok(api.get("/parts/" + part + "/stock", owner.token())).data();
        assertThat(stock.get(0).path("quantity").decimalValue()).isEqualByComparingTo("8");
        assertThat(ok(api.get("/work-orders/" + id + "/steps", owner.token())).data().size()).isGreaterThanOrEqualTo(5);
    }

    @Test
    @Order(6)
    void workOverTheRuleWaitsForAnAdmin() {
        ok(api.post("/approval-rules", owner.token(), Map.of("subjectType", "WORK_ORDER", "minValue", 5000, "level", 1, "approverRole", "ADMIN",
                "description", "An Admin approves repairs of GHS 5,000 or more")));
        String id = ok(api.post("/work-orders", owner.token(), Map.of("assetId", generator, "type", "CORRECTIVE", "priority", "NORMAL",
                "title", "Overhaul", "estimatedCost", 8000))).data().path("workOrder").path("id").asString();
        JsonNode pending = ok(api.post("/work-orders/" + id + "/submit-approval", owner.token(), Map.of("version", wo(id)))).data();
        assertThat(pending.path("workOrder").path("status").asString()).isEqualTo("PENDING_APPROVAL");
        JsonNode approved = ok(api.post("/work-orders/" + id + "/approve", admin.token(), Map.of("version", wo(id), "note", "Go ahead"))).data();
        assertThat(approved.path("workOrder").path("status").asString()).isNotEqualTo("PENDING_APPROVAL");
        ok(api.post("/work-orders/" + id + "/cancel", owner.token(), Map.of("version", wo(id), "reason", "Done under the contract instead")));
    }

    @Test
    @Order(7)
    void aFaultIsReportedAndConverted() {
        JsonNode f = ok(api.post("/fault-requests", officer.token(), Map.of("assetId", generator, "description", "Smoke from the exhaust",
                "usable", true, "mediaIds", List.of(photo(officer))))).data();
        assertThat(f.path("status").asString()).isEqualTo("NEW");
        JsonNode converted = ok(api.post("/fault-requests/" + f.path("id").asString() + "/convert", owner.token(), Map.of("version",
                f.path("version").asLong(), "type", "CORRECTIVE", "priority", "HIGH", "title", "Smoke from the exhaust"))).data();
        assertThat(converted.path("status").asString()).isEqualTo("CONVERTED");
        assertThat(converted.path("workOrderId").asString()).isNotBlank();
    }

    @Test
    @Order(8)
    void aStoreCountPostsItsDifference() {
        JsonNode c = ok(api.post("/store-counts", owner.token(), Map.of("storeId", store, "name", "Month-end count"))).data();
        String id = c.path("id").asString();
        c = ok(api.post("/store-counts/" + id + "/start", owner.token(), Map.of("version", c.path("version").asLong()))).data();
        // eight on the books, seven on the shelf
        ok(api.post("/store-counts/" + id + "/counts", owner.token(), Map.of("lines", List.of(Map.of("partId", part, "counted", 7)))));
        c = ok(api.post("/store-counts/" + id + "/finish", owner.token(), Map.of("version", count(id)))).data();
        JsonNode closed = ok(api.post("/store-counts/" + id + "/close", owner.token(), Map.of("version", count(id), "note", "Checked"))).data();
        assertThat(closed.path("status").asString()).isEqualTo("CLOSED");
        JsonNode stock = ok(api.get("/parts/" + part + "/stock", owner.token())).data();
        assertThat(stock.get(0).path("quantity").decimalValue()).isEqualByComparingTo(new BigDecimal("7"));
    }

    @Test
    @Order(9)
    void reportsSummaryAndReminders() {
        for (String type : List.of("work-orders", "costs", "stock", "part-movements", "vendors")) {
            ApiClient.FileResponse f = api.file("/reports/maintenance/" + type + "?format=xlsx", owner.token());
            assertThat(f.status()).as(type).isEqualTo(200);
        }
        assertThat(api.file("/reports/maintenance/work-orders?format=pdf", owner.token()).status()).isEqualTo(200);
        ok(api.get("/maintenance/summary", owner.token()));
        ok(api.get("/assets/" + generator + "/maintenance", owner.token()));
        JsonNode rule = ok(api.post("/organisation/reminder-rules", owner.token(), Map.of("kind", "*", "offsets", List.of(30, 7)))).data();
        assertThat(rule.path("kind").asString()).isEqualTo("*");
        assertThat(api.post("/organisation/reminder-rules", owner.token(), Map.of("kind", "*", "offsets", List.of(14))).error())
                .isEqualTo("RULE_EXISTS");
        ok(api.get("/tracked-dates?from=" + LocalDate.now() + "&to=" + LocalDate.now().plusYears(1), owner.token()));
        ok(api.get("/notifications", technician.token()));
        ok(api.post("/notifications/read-all", technician.token(), null));
        assertThat(ok(api.get("/notifications/unread-count", technician.token())).data().toString()).contains("0");
    }

    private long wo(String id) {
        return ok(api.get("/work-orders/" + id, owner.token())).data().path("workOrder").path("version").asLong();
    }

    private long count(String id) {
        return ok(api.get("/store-counts/" + id, owner.token())).data().path("version").asLong();
    }
}
