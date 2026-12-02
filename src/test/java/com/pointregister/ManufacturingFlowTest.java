package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Manufacturing pack's features, end to end (Phase 9): machines by criticality with the A machines needing
 * attention; cycle counters driving a plan, a shift's readings entered in one go; each machine's parts list with its
 * stock and the machines a part is on; the features off for an organisation without the pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ManufacturingFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_manufacturing_flow");
    }

    Member owner;
    Member elsewhere;
    String head;
    String packaging;
    String filler;
    String conveyor;
    String compressor;
    String belt;
    String bearing;
    String line;

    @Test
    @Order(1)
    void aFactoryWithMachinesOfEachClass() {
        owner = signUp("Manufacturing Flow Works", "owner@mfgflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'MANUFACTURING')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("MANUFACTURING"))));
        String north = id(ok(api.post("/branches", owner.token(), Map.of("name", "North plant", "type", "BRANCH", "parentId", head))));
        elsewhere = invite(owner, "north@mfgflow.test", "ASSET_MANAGER", north, List.of(north));
        packaging = category(owner, "MANUFACTURING", "PACKAGING");
        filler = asset(owner, packaging, head, "Krones bottle filler", "850000", "2023-04-01", 120,
                Map.of("criticality", "A", "production_line", "Line 1")).path("id").asString();
        conveyor = asset(owner, category(owner, "MANUFACTURING", "CONVEYORS"), head, "Line 1 conveyor", "120000", "2023-04-01", 120,
                Map.of("criticality", "B", "production_line", "Line 1")).path("id").asString();
        compressor = asset(owner, category(owner, "MANUFACTURING", "COMPRESSORS"), head, "Atlas Copco compressor", "210000", "2022-01-10", 120,
                Map.of("criticality", "C")).path("id").asString();
    }

    @Test
    @Order(2)
    void machinesByCriticality() {
        // the filler stops the line
        ok(api.post("/work-orders", owner.token(), Map.of("assetId", filler, "type", "CORRECTIVE", "priority", "CRITICAL",
                "title", "Capper jammed", "outOfService", true)));
        JsonNode c = ok(api.get("/criticality", owner.token())).data();
        assertThat(c.path("machines").asInt()).isEqualTo(3);
        JsonNode a = cls(c, "A");
        assertThat(a.path("machines").asInt()).isEqualTo(1);
        assertThat(a.path("downNow").asInt()).isEqualTo(1);
        assertThat(a.path("breakdowns").asInt()).isEqualTo(1);
        assertThat(a.path("openWorkOrders").asInt()).isEqualTo(1);
        assertThat(cls(c, "B").path("downNow").asInt()).isZero();
        assertThat(cls(c, "C").path("availability").asDouble()).isEqualTo(100.0);
        assertThat(c.path("attention").size()).isEqualTo(1);
        assertThat(c.path("attention").get(0).path("assetId").asString()).isEqualTo(filler);
        assertThat(api.get("/criticality?from=2026-06-01&to=2026-01-01", owner.token()).error()).isEqualTo("DATES_INVALID");
    }

    @Test
    @Order(3)
    void cycleCountersDriveThePlans() {
        ok(api.post("/maintenance-plans", owner.token(), map("name", "Filler lubrication", "planType", "PREVENTIVE", "assetId", filler,
                "meterFieldKey", "cycle_count", "meterInterval", 50000, "rule", "METER", "basis", "FLOATING", "leadMeter", 2000, "priority", "NORMAL",
                "tasks", List.of(Map.of("text", "Lubricate the moving parts", "kind", "CHECK")))));
        ok(api.post("/assets/" + filler + "/meter-readings", owner.token(), Map.of("fieldKey", "cycle_count", "value", 10000,
                "readAt", OffsetDateTime.now().minusDays(3).toString(), "source", "WEB")));
        // the shift's readings: the filler's counter; the compressor has no counter; the conveyor's goes back
        ok(api.post("/assets/" + conveyor + "/meter-readings", owner.token(), Map.of("fieldKey", "cycle_count", "value", 500, "source", "WEB")));
        JsonNode e = ok(api.post("/manufacturing/cycles", owner.token(), Map.of("readings", List.of(
                Map.of("assetId", filler, "value", 16000), Map.of("assetId", compressor, "value", 10), Map.of("assetId", conveyor, "value", 100))))).data();
        assertThat(e.path("saved").asInt()).isEqualTo(1);
        assertThat(e.path("refused").asInt()).isEqualTo(2);
        assertThat(e.path("results").get(1).path("error").asString()).isNotBlank();
        assertThat(api.post("/manufacturing/cycles", owner.token(), Map.of("readings", List.of())).error()).isEqualTo("READINGS_REQUIRED");
        JsonNode cycles = ok(api.get("/manufacturing/cycles", owner.token())).data();
        JsonNode f = machine(cycles, filler);
        assertThat(f.path("lastReading").decimalValue()).isEqualByComparingTo("16000");
        assertThat(f.path("cyclesPerDay").asDouble()).isBetween(1900.0, 2100.0);
        assertThat(f.path("criticality").asString()).isEqualTo("A");
        assertThat(f.path("plans").size()).isEqualTo(1);
        assertThat(f.path("plans").get(0).path("cyclesLeft").decimalValue().signum()).isPositive();
        assertThat(f.path("plans").get(0).path("projectedDue").asString()).isNotBlank();
        assertThat(ok(api.get("/manufacturing/cycles?line=line%201", owner.token())).data().size()).isEqualTo(2);
        assertThat(ok(api.get("/manufacturing/lines", owner.token())).data().toString()).contains("\"line\":\"Line 1\"").contains("\"machines\":2");
    }

    @Test
    @Order(4)
    void aMachinesPartsList() {
        belt = id(ok(api.post("/parts", owner.token(), Map.of("partNumber", "KR-BELT-01", "name", "Main drive belt", "unit", "each"))));
        bearing = id(ok(api.post("/parts", owner.token(), Map.of("partNumber", "SKF-6205", "name", "Bearing 6205", "unit", "each",
                "compatible", Map.of("categoryIds", List.of(packaging))))));
        String store = id(ok(api.post("/stores", owner.token(), Map.of("name", "Plant store", "branchId", head))));
        ok(api.post("/part-movements", owner.token(), Map.of("kind", "RECEIVE", "partId", belt, "storeId", store, "quantity", 3, "unitCost", 450)));
        JsonNode l = ok(api.post("/machines/" + filler + "/parts", owner.token(), map("partId", belt, "quantity", 2, "position", "Main drive"))).data();
        assertThat(l.path("onHand").decimalValue()).isEqualByComparingTo("3");
        assertThat(api.post("/machines/" + filler + "/parts", owner.token(), map("partId", belt)).error()).isEqualTo("PART_ALREADY_LISTED");
        assertThat(api.post("/machines/" + filler + "/parts", owner.token(), map("partId", belt, "quantity", 0)).status()).isIn(400, 409);
        JsonNode list = ok(api.get("/machines/" + filler + "/parts", owner.token())).data();
        assertThat(list.path("lines").size()).isEqualTo(1);
        assertThat(list.path("lines").get(0).path("quantity").decimalValue()).isEqualByComparingTo("2");
        // the bearing is marked compatible with the packaging machines
        assertThat(list.path("compatible").toString()).contains(bearing).doesNotContain(belt);
        assertThat(ok(api.get("/parts/" + belt + "/machines", owner.token())).data().toString()).contains(filler);
        String lineId = l.path("id").asString();
        JsonNode changed = ok(api.patch("/machines/" + filler + "/parts/" + lineId, owner.token(), map("version", l.path("version").asLong(),
                "quantity", 3))).data();
        assertThat(changed.path("quantity").decimalValue()).isEqualByComparingTo("3");
        // a line is reached only through its own machine
        assertThat(api.get("/machines/" + conveyor + "/parts", owner.token()).status()).isEqualTo(200);
        assertThat(api.patch("/machines/" + conveyor + "/parts/" + lineId, owner.token(), map("version", 1, "quantity", 1)).status()).isEqualTo(404);
        line = lineId;
    }

    @Test
    @Order(5)
    void theGateAndReach() {
        assertThat(api.get("/machines/" + filler + "/parts", elsewhere.token()).status()).isEqualTo(404);
        assertThat(ok(api.get("/criticality", elsewhere.token())).data().path("machines").asInt()).isZero();
        assertThat(ok(api.get("/manufacturing/cycles", elsewhere.token())).data().size()).isZero();
        assertThat(ok(api.get("/parts/" + belt + "/machines", elsewhere.token())).data().size()).isZero();
        Member plain = signUp("Plain Works Ltd", "owner@plainworks.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.get("/criticality", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/manufacturing/cycles", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/machines/" + filler + "/parts", plain.token()).status()).isEqualTo(404);
        long v = ok(api.get("/machines/" + filler + "/parts", owner.token())).data().path("lines").get(0).path("version").asLong();
        ok(api.send("DELETE", "/machines/" + filler + "/parts/" + line + "?version=" + v, owner.token(), null, null));
        assertThat(ok(api.get("/machines/" + filler + "/parts", owner.token())).data().path("lines").size()).isZero();
        assertThat(LocalDate.now()).isNotNull();
    }

    private static JsonNode cls(JsonNode criticality, String name) {
        for (JsonNode c : criticality.path("classes")) if (name.equals(c.path("criticality").asString())) return c;
        throw new AssertionError("No class " + name + " in " + criticality);
    }

    private static JsonNode machine(JsonNode cycles, String asset) {
        for (JsonNode m : cycles) if (asset.equals(m.path("assetId").asString())) return m;
        throw new AssertionError("No machine " + asset + " in " + cycles);
    }
}
