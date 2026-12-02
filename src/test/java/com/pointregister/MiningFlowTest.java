package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Mining and Heavy Equipment pack's features, end to end (Phase 9): a component's life run with its machine's
 * meter, fitted and taken off; the availability report; the fleet at each site and the moves between sites with the
 * engine hours at both ends; criticality shared with Manufacturing; the features off for an organisation without the
 * pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MiningFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_mining_flow");
    }

    Member owner;
    Member elsewhere;
    String head;
    String north;
    String excavator;
    String truck;
    String engine;

    @Test
    @Order(1)
    void aMineWithMachinesAndAComponent() {
        owner = signUp("Mining Flow Contractors", "owner@miningflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'MINING')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("MINING"))));
        north = id(ok(api.post("/branches", owner.token(), Map.of("name", "North pit", "type", "BRANCH", "parentId", head))));
        elsewhere = invite(owner, "north@miningflow.test", "ASSET_MANAGER", north, List.of(north));
        excavator = asset(owner, category(owner, "MINING", "EXCAVATORS"), head, "CAT 336 excavator", "2400000", "2022-03-01", 120,
                Map.of("fleet_number", "EX-01", "criticality", "A")).path("id").asString();
        truck = asset(owner, category(owner, "MINING", "HAUL_TRUCKS"), head, "CAT 777 haul truck", "6500000", "2021-07-01", 120,
                Map.of("fleet_number", "HT-07", "criticality", "A")).path("id").asString();
        engine = asset(owner, category(owner, "MINING", "ENGINES"), head, "C9.3 engine, serial 9F2", "380000", "2022-03-01", 60,
                Map.of("component_life_hours", 12000, "component_hours", 3000)).path("id").asString();
        reading(excavator, 1000, OffsetDateTime.now().minusDays(3));
        reading(excavator, 1060, OffsetDateTime.now().minusHours(1));
    }

    @Test
    @Order(2)
    void aComponentRunsWithItsMachine() {
        JsonNode fitted = ok(api.post("/mining/components/" + engine + "/fit", owner.token(), map("machineId", excavator))).data();
        assertThat(fitted.path("component").path("hours").decimalValue()).isEqualByComparingTo("3000");
        assertThat(fitted.path("component").path("machineId").asString()).isEqualTo(excavator);
        assertThat(api.post("/mining/components/" + engine + "/fit", owner.token(), map("machineId", truck)).error()).isEqualTo("COMPONENT_FITTED");
        assertThat(api.post("/mining/components/" + excavator + "/fit", owner.token(), map("machineId", truck)).error()).isEqualTo("NOT_A_COMPONENT");
        // the excavator works 40 more hours: so does its engine
        reading(excavator, 1100, null);
        JsonNode list = ok(api.get("/mining/components", owner.token())).data();
        assertThat(list.size()).isEqualTo(1);
        JsonNode e = list.get(0);
        assertThat(e.path("hours").decimalValue()).isEqualByComparingTo("3040");
        assertThat(e.path("usedPercent").asDouble()).isEqualTo(25.3);
        assertThat(e.path("state").asString()).isEqualTo("OK");
        assertThat(e.path("fleetNumber").asString()).isEqualTo("EX-01");
        assertThat(e.path("projectedChangeOut").asString()).isNotBlank();
        assertThat(ok(api.get("/mining/machines/" + excavator + "/components", owner.token())).data().size()).isEqualTo(1);
        // rebuilt: off the machine, and back to zero hours
        JsonNode off = ok(api.post("/mining/components/" + engine + "/remove", owner.token(), map("version", e.path("fitVersion").asLong(),
                "reason", "REBUILD", "note", "Sent for rebuild"))).data();
        assertThat(off.path("component").path("hours").decimalValue()).isEqualByComparingTo("0");
        assertThat(off.path("component").path("machineId").isMissingNode() || off.path("component").path("machineId").isNull()).isTrue();
        assertThat(off.path("history").get(0).path("componentHoursAtRemoval").decimalValue()).isEqualByComparingTo("3040");
        assertThat(api.post("/mining/components/" + engine + "/remove", owner.token(), map("version", 0, "reason", "OTHER")).error())
                .isEqualTo("COMPONENT_NOT_FITTED");
    }

    @Test
    @Order(3)
    void theAvailabilityReport() {
        ok(api.post("/work-orders", owner.token(), Map.of("assetId", truck, "type", "CORRECTIVE", "priority", "CRITICAL",
                "title", "Final drive leaking", "outOfService", true)));
        JsonNode a = ok(api.get("/mining/availability", owner.token())).data();
        assertThat(a.path("total").path("machines").asInt()).isEqualTo(2);
        assertThat(a.path("total").path("breakdowns").asInt()).isEqualTo(1);
        JsonNode byMachine = ok(api.get("/mining/availability?groupBy=MACHINE", owner.token())).data().path("groups");
        JsonNode ex = null;
        for (JsonNode g : byMachine) if (excavator.equals(g.path("key").asString())) ex = g;
        assertThat(ex).isNotNull();
        assertThat(ex.path("operatingHours").asDouble()).isEqualTo(100.0);
        assertThat(ex.path("utilisation").asDouble()).isPositive();
        assertThat(api.get("/mining/availability?groupBy=COLOUR", owner.token()).error()).isEqualTo("GROUP_BY_INVALID");
        // criticality is shared with Manufacturing
        assertThat(ok(api.get("/criticality", owner.token())).data().path("machines").asInt()).isEqualTo(2);
    }

    @Test
    @Order(4)
    void sitesAndTheMovesBetweenThem() {
        String northPit = id(ok(api.post("/locations", owner.token(), Map.of("branchId", north, "type", "SITE", "name", "North pit yard",
                "code", "NP-Y"))));
        JsonNode m = ok(api.post("/movements", owner.token(), Map.of("type", "BRANCH_TO_BRANCH", "fromBranchId", head, "toBranchId", north,
                "notes", "Excavator to the north pit", "assetIds", List.of(excavator)))).data();
        String id = m.path("movement").path("id").asString();
        JsonNode sent = ok(api.post("/movements/" + id + "/dispatch", owner.token(), Map.of("version", m.path("movement").path("version").asLong(),
                "items", List.of(Map.of("assetId", excavator)), "carrier", "Lowbed LB-2"))).data();
        JsonNode sites = ok(api.get("/mining/sites", owner.token())).data();
        assertThat(site(sites, head).path("outbound").asInt()).isEqualTo(1);
        ok(api.post("/movements/" + id + "/receive", owner.token(), Map.of("version", sent.path("movement").path("version").asLong(),
                "items", List.of(Map.of("assetId", excavator)), "toLocationId", northPit)));
        // driven the last stretch: 6 hours on the meter at arrival
        reading(excavator, 1106, null);
        JsonNode moves = ok(api.get("/mining/site-transfers", owner.token())).data();
        assertThat(moves.path("count").asLong()).isEqualTo(1);
        JsonNode item = moves.path("pageResult").get(0).path("items").get(0);
        assertThat(item.path("hoursAtDispatch").decimalValue()).isEqualByComparingTo("1100");
        assertThat(item.path("hoursAtArrival").decimalValue()).isEqualByComparingTo("1106");
        assertThat(item.path("ranInTransit").asBoolean()).isTrue();
        assertThat(site(ok(api.get("/mining/sites", owner.token())).data(), north).path("machines").asInt()).isEqualTo(1);
    }

    @Test
    @Order(5)
    void theGateAndReach() {
        // the north pit's manager sees its excavator, not the head office's truck or engine
        assertThat(ok(api.get("/mining/availability", elsewhere.token())).data().path("total").path("machines").asInt()).isEqualTo(1);
        assertThat(ok(api.get("/mining/components", elsewhere.token())).data().size()).isZero();
        assertThat(api.get("/mining/components/" + engine, elsewhere.token()).status()).isEqualTo(404);
        Member plain = signUp("Plain Quarry Ltd", "owner@plainquarry.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.get("/mining/components", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/mining/availability", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/mining/sites", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
    }

    private void reading(String asset, int value, OffsetDateTime at) {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("fieldKey", "engine_hours", "value", value, "source", "WEB"));
        if (at != null) body.put("readAt", at.toString());
        ok(api.post("/assets/" + asset + "/meter-readings", owner.token(), body));
    }

    private static JsonNode site(JsonNode sites, String branch) {
        for (JsonNode s : sites) if (branch.equals(s.path("branchId").asString())) return s;
        throw new AssertionError("No site " + branch + " in " + sites);
    }
}
