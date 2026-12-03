package com.pointregister;

import com.pointregister.fleet.application.FleetLicenceJob;
import com.pointregister.realestate.application.RealEstateReminderJob;
import com.pointregister.support.ApiClient;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Today's sector packs together (Phase 9: Fleet follow-ups, Real Estate, Healthcare, Manufacturing, Mining, Banking, and
 * V69's lookups), in one organisation that runs them all, where the pack flow tests each run one: the nightly
 * reminders that need V69 (a lease ending, a document expiring, a driver's licence; each told once); criticality across
 * Manufacturing and Mining with the sector switcher; a member limited to one sector seeing nothing of the others; the
 * data-wipe hold on a disposal as well as an exit; a create sent twice with one Idempotency-Key entered once; and the
 * vendor contracts of Healthcare following the switcher.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase9PacksIntegrationTest extends FlowTestSupport {
    private static final List<String> PACKS = List.of("FLEET", "REAL_ESTATE", "HEALTHCARE", "MANUFACTURING", "MINING", "BANKING");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_phase9_packs");
    }

    @Autowired
    RealEstateReminderJob estateReminders;
    @Autowired
    FleetLicenceJob licenceReminders;

    Member owner;
    Member factoryOnly;
    String head;
    String filler;
    String excavator;
    String monitor;
    String server;
    String unit;

    @Test
    @Order(1)
    void oneOrganisationRunsEveryPackOfToday() {
        owner = signUp("Phase Nine Holdings", "owner@phase9.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        for (String pack : PACKS) {
            TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', '" + pack + "')");
        }
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", PACKS)));
        JsonNode features = ok(api.get("/organisation/features", owner.token())).data();
        for (String f : List.of("FUEL_LOG", "PROPERTY_TREE", "UPTIME_BY_DEPARTMENT", "CYCLE_MAINTENANCE", "COMPONENT_LIFE", "DATA_WIPE", "CRITICALITY")) {
            assertThat(features.toString()).as("feature " + f).contains(f);
        }
        filler = asset(owner, category(owner, "MANUFACTURING", "PACKAGING"), head, "Krones bottle filler", "850000", "2023-04-01", 120,
                Map.of("criticality", "A")).path("id").asString();
        excavator = asset(owner, category(owner, "MINING", "EXCAVATORS"), head, "CAT 336 excavator", "2400000", "2022-03-01", 120,
                Map.of("fleet_number", "EX-01", "criticality", "A")).path("id").asString();
        monitor = asset(owner, category(owner, "HEALTHCARE", "PATIENT_MONITORING"), head, "Mindray patient monitor", "25000", "2025-01-10", 84,
                Map.of("department", "ICU")).path("id").asString();
        server = asset(owner, category(owner, "BANKING", "SERVERS_STORAGE"), head, "HPE ProLiant DL380", "95000", "2022-05-01", 60,
                map("serial_number", "HPE-380-1", "hostname", "CBS-DB-01", "data_classification", "Customer data", "encryption", true))
                .path("id").asString();
    }

    @Test
    @Order(2)
    void theNightlyRemindersFindTheirOrganisationsAndTellOnce() {
        // a unit let until next week, a fire certificate expiring, a driver's licence expiring
        String site = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "type", "SITE", "name", "Phase Nine Court", "code", "P9C"))));
        unit = id(ok(api.post("/locations", owner.token(), Map.of("branchId", head, "parentId", site, "type", "ROOM", "name", "Unit 1", "code", "P9C-1"))));
        ok(api.post("/real-estate/leases", owner.token(), map("locationId", unit, "tenantName", "Akua Mensah", "startsOn",
                LocalDate.now().minusMonths(11).toString(), "endsOn", LocalDate.now().plusDays(7).toString(), "rentAmount", 3000, "rentPeriod", "MONTHLY")));
        ok(api.post("/real-estate/documents", owner.token(), map("locationId", site, "docType", "FIRE_CERTIFICATE", "title", "Fire certificate",
                "expiresOn", LocalDate.now().plusDays(10).toString(), "mediaId", document(owner))));
        ok(api.post("/fleet/drivers", owner.token(), Map.of("fullName", "Kwaku Mensah", "branchId", head, "licenceNumber", "DL-900001",
                "licenceExpiry", LocalDate.now().plusDays(5).toString())));
        // the jobs list the organisations through V69's lookups, as the nightly run does, with nobody signed in
        assertThat(estateReminders.remind(LocalDate.now())).isEqualTo(2);
        assertThat(licenceReminders.remind(LocalDate.now())).isGreaterThanOrEqualTo(1);
        String inbox = ok(api.get("/notifications", owner.token())).data().toString();
        assertThat(inbox).contains("Lease ends soon").contains("Expires soon: Fire certificate");
        // told once: the next morning has nothing new
        assertThat(estateReminders.remind(LocalDate.now())).isZero();
        assertThat(licenceReminders.remind(LocalDate.now())).isZero();
    }

    @Test
    @Order(3)
    void criticalitySpansManufacturingAndMiningAndFollowsTheSwitcher() {
        ok(api.post("/work-orders", owner.token(), Map.of("assetId", excavator, "type", "CORRECTIVE", "priority", "CRITICAL",
                "title", "Hydraulic hose burst", "outOfService", true)));
        JsonNode all = ok(api.get("/criticality", owner.token())).data();
        // the filler and the excavator; not the monitor (Healthcare has no criticality classes) nor the server
        assertThat(all.path("machines").asInt()).isEqualTo(2);
        assertThat(all.path("attention").toString()).contains(excavator).doesNotContain(filler);
        JsonNode mining = ok(api.get("/criticality?sector=MINING", owner.token())).data();
        assertThat(mining.path("machines").asInt()).isEqualTo(1);
        assertThat(ok(api.get("/criticality?sector=HEALTHCARE", owner.token())).data().path("machines").asInt()).isZero();
        // the Mining availability report sees the breakdown; Healthcare's uptime does not count the excavator
        assertThat(ok(api.get("/mining/availability", owner.token())).data().path("total").path("breakdowns").asInt()).isEqualTo(1);
        assertThat(ok(api.get("/healthcare/uptime", owner.token())).data().path("deviceCount").asInt()).isEqualTo(1);
    }

    @Test
    @Order(4)
    void aMemberLimitedToOneSectorSeesNothingOfTheOthers() {
        factoryOnly = inviteToSector("factory@phase9.test", "MANUFACTURING");
        assertThat(ok(api.get("/criticality", factoryOnly.token())).data().path("machines").asInt()).isEqualTo(1);
        assertThat(ok(api.get("/healthcare/uptime", factoryOnly.token())).data().path("deviceCount").asInt()).isZero();
        assertThat(ok(api.get("/mining/availability", factoryOnly.token())).data().path("total").path("machines").asInt()).isZero();
        assertThat(ok(api.get("/banking/it-assets", factoryOnly.token())).data().path("devices").asInt()).isZero();
        assertThat(api.get("/mining/machines/" + excavator + "/components", factoryOnly.token()).status()).isEqualTo(404);
        assertThat(ok(api.get("/manufacturing/cycles", factoryOnly.token())).data().size()).isZero();
    }

    @Test
    @Order(5)
    void theDataWipeHoldStopsADisposalTooUntilTheWipe() {
        JsonNode d = ok(api.post("/disposals", owner.token(), Map.of("assetIds", List.of(server), "method", "SCRAP", "reason", "End of life",
                "currency", "GHS", "mediaIds", List.of(document(owner))))).data();
        var submitted = api.post("/disposals/" + d.path("id").asString() + "/submit", owner.token(), Map.of("version", d.path("version").asLong()));
        assertThat(submitted.error()).isEqualTo("ASSET_HELD");
        assertThat(submitted.body().path("message").asString()).contains("data wipe");
        ok(api.post("/banking/data-wipes", owner.token(), map("assetId", server, "method", "DESTROY", "performedBy", "IT", "verified", true)));
        long version = ok(api.get("/disposals/" + d.path("id").asString(), owner.token())).data().path("version").asLong();
        ok(api.post("/disposals/" + d.path("id").asString() + "/submit", owner.token(), Map.of("version", version)));
    }

    @Test
    @Order(6)
    void aCreateSentTwiceWithOneKeyIsEnteredOnce() {
        ok(api.post("/assets/" + filler + "/meter-readings", owner.token(), Map.of("fieldKey", "cycle_count", "value", 1000, "source", "WEB")));
        ApiClient keyed = api.withHeader("Idempotency-Key", UUID.randomUUID().toString());
        Map<String, Object> shift = Map.of("readings", List.of(Map.of("assetId", filler, "value", 5000)));
        var first = keyed.post("/manufacturing/cycles", owner.token(), shift);
        var again = keyed.post("/manufacturing/cycles", owner.token(), shift);
        assertThat(first.status()).isEqualTo(200);
        assertThat(again.raw().headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(ok(api.get("/assets/" + filler + "/meter-readings?fieldKey=cycle_count", owner.token())).data().path("count").asLong())
                .isEqualTo(2);
        ApiClient wipeKey = api.withHeader("Idempotency-Key", UUID.randomUUID().toString());
        Map<String, Object> wipe = map("assetId", monitor, "method", "CLEAR", "performedBy", "Biomedical engineer");
        String number = ok(wipeKey.post("/banking/data-wipes", owner.token(), wipe)).data().path("number").asString();
        assertThat(ok(wipeKey.post("/banking/data-wipes", owner.token(), wipe)).data().path("number").asString()).isEqualTo(number);
        assertThat(ok(api.get("/banking/data-wipes?assetId=" + monitor, owner.token())).data().path("count").asLong()).isEqualTo(1);
    }

    @Test
    @Order(7)
    void healthcareVendorContractsFollowTheSwitcher() {
        String vendor = id(ok(api.post("/third-parties", owner.token(), Map.of("name", "MedTech Services", "type", "VENDOR_REPAIRER"))));
        ok(api.post("/service-contracts", owner.token(), Map.of("vendorId", vendor, "number", "MED-9", "scope", Map.of("assetIds", List.of(monitor)),
                "startDate", LocalDate.now().minusMonths(1).toString(), "endDate", LocalDate.now().plusMonths(11).toString(), "value", 12000,
                "currency", "GHS", "visitsPerYear", 2)));
        assertThat(ok(api.get("/healthcare/vendors", owner.token())).data().path("vendors").toString()).contains("MedTech Services");
        assertThat(ok(api.get("/healthcare/vendors?sector=MINING", owner.token())).data().path("vendors").size()).isZero();
        assertThat(ok(api.get("/healthcare/vendors", factoryOnly.token())).data().path("vendors").size()).isZero();
    }

    /** An asset manager of every branch, limited to one sector. */
    private Member inviteToSector(String email, String sector) {
        ok(api.post("/invitations", owner.token(), map("email", email, "fullName", "Factory manager", "roleCode", "ASSET_MANAGER",
                "homeBranchId", head, "branchScope", "ALL", "sectorScope", "SELECTED", "sectorCodes", List.of(sector))));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq(email), anyString(), anyString(), anyString(), link.capture());
        var accepted = api.post("/invitations/accept", null, Map.of("token", link.getValue(), "password", PASSWORD));
        assertThat(accepted.status()).as("accept " + accepted.body()).isEqualTo(200);
        return me(accepted.data().path("accessToken").asString());
    }
}
