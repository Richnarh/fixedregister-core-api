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
 * The Real Estate and Facilities pack's features, end to end (Phase 9): the property tree with occupancy rolled up;
 * leases (one per unit); the tenant's link and page, where a fault goes into the fault inbox, on the unit's assets only;
 * the document vault with its files; the features off for an organisation without the pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RealEstateFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_real_estate_flow");
    }

    Member owner;
    Member elsewhere;
    String head;
    String site;
    String unitA1;
    String unitA2;
    String airCon;
    String generator;
    String otherUnitAsset;
    String lease;
    String token;

    @Test
    @Order(1)
    void aPropertyWithBlocksFloorsAndUnits() {
        owner = signUp("Estate Flow Properties", "owner@estateflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'REAL_ESTATE')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("REAL_ESTATE"))));
        String north = id(ok(api.post("/branches", owner.token(), Map.of("name", "North estate", "type", "BRANCH", "parentId", head))));
        elsewhere = invite(owner, "north@estateflow.test", "FIELD_OFFICER", north, List.of(north));
        site = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "type", "SITE", "name", "Cantonments Court", "code", "CC"))));
        String block = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "parentId", site, "type", "BUILDING", "name", "Block A",
                "code", "CC-A"))));
        String floor = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "parentId", block, "type", "FLOOR", "name", "Ground floor",
                "code", "CC-A-0"))));
        unitA1 = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "parentId", floor, "type", "ROOM", "name", "Unit A1",
                "code", "CC-A-01"))));
        unitA2 = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "parentId", floor, "type", "ROOM", "name", "Unit A2",
                "code", "CC-A-02"))));
        airCon = located(category(owner, "REAL_ESTATE", "HVAC"), "Split AC, Unit A1", unitA1);
        generator = located(category(owner, "REAL_ESTATE", "GENERATORS"), "Block A generator", block);
        otherUnitAsset = located(category(owner, "REAL_ESTATE", "HVAC"), "Split AC, Unit A2", unitA2);
        JsonNode tree = ok(api.get("/real-estate/tree", owner.token())).data();
        assertThat(tree.size()).isEqualTo(1);
        assertThat(tree.get(0).path("units").asInt()).isEqualTo(2);
        assertThat(tree.get(0).path("vacant").asInt()).isEqualTo(2);
    }

    @Test
    @Order(2)
    void aUnitIsLetOnceAndTheTreeShowsIt() {
        JsonNode l = ok(api.post("/real-estate/leases", owner.token(), map("locationId", unitA1, "tenantName", "Akua Mensah",
                "tenantPhone", "+233244123456", "startsOn", LocalDate.now().minusDays(300).toString(), "endsOn", LocalDate.now().plusDays(20).toString(),
                "rentAmount", 9000, "rentPeriod", "QUARTERLY", "deposit", 6000))).data();
        lease = l.path("id").asString();
        assertThat(l.path("state").asString()).isEqualTo("ENDING");
        assertThat(l.path("monthlyRent").decimalValue()).isEqualByComparingTo("3000");
        // a deposit entered by mistake can be removed
        JsonNode cleared = ok(api.patch("/real-estate/leases/" + lease, owner.token(), map("version", l.path("version").asLong(),
                "clearDeposit", true))).data();
        assertThat(cleared.path("deposit").asString("")).isEmpty();
        assertThat(api.post("/real-estate/leases", owner.token(), map("locationId", unitA1, "tenantName", "Someone else",
                "startsOn", LocalDate.now().toString(), "endsOn", LocalDate.now().plusYears(1).toString(), "rentAmount", 1)).error()).isEqualTo("UNIT_LET");
        assertThat(api.post("/real-estate/leases", owner.token(), map("locationId", unitA2, "tenantName", "Backwards",
                "startsOn", LocalDate.now().toString(), "endsOn", LocalDate.now().minusDays(1).toString(), "rentAmount", 1)).error()).isEqualTo("DATES_INVALID");
        JsonNode root = ok(api.get("/real-estate/tree", owner.token())).data().get(0);
        assertThat(root.path("let").asInt()).isEqualTo(1);
        assertThat(root.path("vacant").asInt()).isEqualTo(1);
        assertThat(root.path("monthlyRent").decimalValue()).isEqualByComparingTo("3000");
        assertThat(ok(api.get("/real-estate/leases?endingWithin=30", owner.token())).data().toString()).contains("Akua Mensah");
    }

    @Test
    @Order(3)
    void theTenantReportsAFaultOnTheirUnitFromTheirLink() {
        JsonNode link = ok(api.post("/real-estate/leases/" + lease + "/tenant-link", owner.token(), null)).data();
        token = link.path("token").asString();
        assertThat(link.path("url").asString()).endsWith("/tenant/" + token);
        JsonNode page = ok(api.get("/public/tenant/" + token, null)).data();
        assertThat(page.path("unit").asString()).isEqualTo("Unit A1");
        assertThat(page.path("property").asString()).isEqualTo("Cantonments Court");
        // the unit's own air conditioner and the block's generator; not the next unit's
        assertThat(page.path("assets").toString()).contains(airCon).contains(generator).doesNotContain(otherUnitAsset);
        JsonNode reported = ok(api.post("/public/tenant/" + token + "/faults", null, map("assetId", airCon, "description", "The AC drips water",
                "usable", true))).data();
        assertThat(reported.path("reference").asString()).startsWith("FR-");
        assertThat(ok(api.get("/fault-requests", owner.token())).data().toString()).contains("The AC drips water").contains("Akua Mensah");
        assertThat(api.post("/public/tenant/" + token + "/faults", null, map("assetId", otherUnitAsset, "description", "Not mine", "usable", true))
                .status()).isEqualTo(404);
        assertThat(api.get("/public/tenant/notatokenatallnotatokenatall123", null).status()).isEqualTo(404);
        // a new link stops the old one
        String second = ok(api.post("/real-estate/leases/" + lease + "/tenant-link", owner.token(), null)).data().path("token").asString();
        assertThat(api.get("/public/tenant/" + token, null).status()).isEqualTo(404);
        assertThat(api.get("/public/tenant/" + second, null).status()).isEqualTo(200);
        token = second;
        assertThat(ok(api.get("/real-estate/tree", owner.token())).data().toString()).contains("\"openFaults\":1");
    }

    @Test
    @Order(4)
    void theDocumentVault() {
        String file = document(owner);
        JsonNode d = ok(api.post("/real-estate/documents", owner.token(), map("locationId", site, "docType", "FIRE_CERTIFICATE",
                "title", "Fire certificate 2026", "reference", "GNFS/CC/2026/14", "issuedOn", LocalDate.now().minusMonths(11).toString(),
                "expiresOn", LocalDate.now().plusDays(10).toString(), "mediaId", file))).data();
        assertThat(d.path("expiry").asString()).isEqualTo("EXPIRING");
        String docId = d.path("id").asString();
        JsonNode noExpiry = ok(api.patch("/real-estate/documents/" + docId, owner.token(), map("version", d.path("version").asLong(),
                "clearExpiresOn", true))).data();
        assertThat(noExpiry.path("expiry").asString()).isEqualTo("NONE");
        ok(api.patch("/real-estate/documents/" + docId, owner.token(), map("version", noExpiry.path("version").asLong(),
                "expiresOn", LocalDate.now().plusDays(10).toString())));
        assertThat(ok(api.get("/real-estate/documents?locationId=" + site, owner.token())).data().size()).isEqualTo(1);
        assertThat(ok(api.get("/real-estate/documents?expiringWithin=30", owner.token())).data().size()).isEqualTo(1);
        assertThat(ok(api.get("/real-estate/documents?docType=TITLE_DEED", owner.token())).data().size()).isZero();
        ok(api.get("/media/" + file + "/download-url", owner.token()));
        assertThat(api.post("/real-estate/documents", owner.token(), map("locationId", site, "docType", "OTHER", "title", "No file")).error())
                .isEqualTo("FILE_REQUIRED");
        assertThat(api.post("/real-estate/documents", owner.token(), map("locationId", site, "docType", "OTHER", "title", "Bad dates",
                "mediaId", document(owner), "issuedOn", "2026-06-01", "expiresOn", "2026-01-01")).error()).isEqualTo("DATES_INVALID");
    }

    @Test
    @Order(5)
    void endingTheLeaseStopsTheLinkAndTheGateAndReachHold() {
        long version = ok(api.get("/real-estate/leases/" + lease, owner.token())).data().path("version").asLong();
        JsonNode ended = ok(api.post("/real-estate/leases/" + lease + "/end", owner.token(), map("version", version, "note", "Moved out"))).data();
        assertThat(ended.path("status").asString()).isEqualTo("ENDED");
        assertThat(api.get("/public/tenant/" + token, null).status()).isEqualTo(404);
        assertThat(ok(api.get("/real-estate/tree", owner.token())).data().get(0).path("let").asInt()).isZero();
        // an organisation without the pack
        Member plain = signUp("Plain Estates Ltd", "owner@plainestate.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.get("/real-estate/tree", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/real-estate/leases/" + lease, plain.token()).status()).isEqualTo(404);
        // an officer of another branch sees none of it
        assertThat(api.get("/real-estate/leases/" + lease, elsewhere.token()).status()).isEqualTo(404);
        assertThat(ok(api.get("/real-estate/tree", elsewhere.token())).data().size()).isZero();
    }

    private String located(String categoryId, String name, String locationId) {
        String asset = asset(owner, categoryId, head, name, "4500", "2025-01-10", 84).path("id").asString();
        ok(api.post("/assets/" + asset + "/move", owner.token(), Map.of("version", version("/assets/" + asset, owner), "locationId", locationId)));
        return asset;
    }
}
