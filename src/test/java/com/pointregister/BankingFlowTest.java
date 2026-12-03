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
 * The Banking and Finance pack's features, end to end (Phase 9): the IT inventory's flags; a licence's seats; a laptop
 * with customer data held until its data wipe is recorded, then its certificate; the Bank of Ghana CISD report; the
 * features off for an organisation without the pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BankingFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_banking_flow");
    }

    Member owner;
    Member elsewhere;
    String head;
    String laptop;
    String server;
    String office;
    String licence;
    String wipe;

    @Test
    @Order(1)
    void aBankWithItsDevices() {
        owner = signUp("Banking Flow Savings", "owner@bankflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'BANKING')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("BANKING"))));
        String north = id(ok(api.post("/branches", owner.token(), Map.of("name", "Osu branch", "type", "BRANCH", "parentId", head))));
        elsewhere = invite(owner, "osu@bankflow.test", "ASSET_MANAGER", north, List.of(north));
        String laptops = category(owner, "BANKING", "DESKTOPS_LAPTOPS");
        laptop = asset(owner, laptops, head, "Dell Latitude 5440", "14000", "2023-01-10", 48, map("serial_number", "DL-5440-01",
                "hostname", "ACC-LT-001", "data_classification", "Customer data", "encryption", false,
                "support_expiry", LocalDate.now().minusDays(10).toString())).path("id").asString();
        server = asset(owner, category(owner, "BANKING", "SERVERS_STORAGE"), head, "HPE ProLiant DL380", "95000", "2022-05-01", 60,
                map("serial_number", "HPE-380-7", "hostname", "CBS-DB-01", "ip_address", "10.0.0.5", "data_classification", "Customer data",
                        "encryption", true)).path("id").asString();
        // a firewall given the server's address by mistake
        asset(owner, category(owner, "BANKING", "NETWORK_SECURITY"), head, "Fortinet FortiGate 100F", "38000", "2024-02-01", 60,
                map("serial_number", "FG100F-22", "hostname", "FW-HQ-01", "ip_address", "10.0.0.5", "data_classification", "Internal"));
        office = asset(owner, category(owner, "BANKING", "SOFTWARE"), head, "Microsoft 365 E3", "60000", "2026-01-01", 12,
                map("licence_key", "MS-EA-77812", "licence_seats", 2, "licence_expiry", LocalDate.now().plusDays(30).toString())).path("id").asString();
        licence = office;
    }

    @Test
    @Order(2)
    void theItInventoryFlagsWhatNeedsAttention() {
        JsonNode inv = ok(api.get("/banking/it-assets", owner.token())).data();
        assertThat(inv.path("devices").asInt()).isEqualTo(3);
        assertThat(inv.path("flagged").path("UNENCRYPTED_DATA").asInt()).isEqualTo(1);
        assertThat(inv.path("flagged").path("DUPLICATE_IP").asInt()).isEqualTo(2);
        assertThat(inv.path("flagged").path("SUPPORT_EXPIRED").asInt()).isEqualTo(1);
        JsonNode unencrypted = ok(api.get("/banking/it-assets?flag=UNENCRYPTED_DATA", owner.token())).data().path("page");
        assertThat(unencrypted.path("count").asLong()).isEqualTo(1);
        assertThat(unencrypted.path("pageResult").get(0).path("assetId").asString()).isEqualTo(laptop);
        assertThat(ok(api.get("/banking/it-assets?q=cbs-db", owner.token())).data().path("page").path("count").asLong()).isEqualTo(1);
    }

    @Test
    @Order(3)
    void aLicencesSeats() {
        JsonNode l = ok(api.get("/banking/licences", owner.token())).data().get(0);
        assertThat(l.path("seats").asInt()).isEqualTo(2);
        assertThat(l.path("state").asString()).isEqualTo("EXPIRING");
        ok(api.post("/banking/licences/" + licence + "/seats", owner.token(), map("assetId", laptop)));
        JsonNode d = ok(api.post("/banking/licences/" + licence + "/seats", owner.token(), map("membershipId", owner.membershipId()))).data();
        assertThat(d.path("licence").path("used").asInt()).isEqualTo(2);
        assertThat(d.path("licence").path("free").asInt()).isZero();
        assertThat(api.post("/banking/licences/" + licence + "/seats", owner.token(), map("assetId", server)).error()).isEqualTo("NO_FREE_SEAT");
        assertThat(api.post("/banking/licences/" + licence + "/seats", owner.token(), map("assetId", laptop, "membershipId", owner.membershipId()))
                .error()).isEqualTo("HOLDER_REQUIRED");
        assertThat(api.post("/banking/licences/" + laptop + "/seats", owner.token(), map("assetId", server)).error()).isEqualTo("NOT_A_LICENCE");
        JsonNode seat = d.path("seats").get(0);
        JsonNode freed = ok(api.send("DELETE", "/banking/licences/" + licence + "/seats/" + seat.path("id").asString() + "?version="
                + seat.path("version").asLong(), owner.token(), null, null)).data();
        assertThat(freed.path("licence").path("used").asInt()).isEqualTo(1);
    }

    @Test
    @Order(4)
    void aLaptopWithCustomerDataLeavesOnlyAfterItsDataWipe() {
        // held: its data must be wiped first
        var held = api.post("/asset-exits", owner.token(), map("assetId", laptop, "version", version("/assets/" + laptop, owner),
                "type", "SOLD", "reason", "Replaced", "proceeds", 500, "currency", "GHS", "counterparty", "Staff member",
                "mediaIds", List.of(document(owner))));
        assertThat(held.error()).isEqualTo("ASSET_HELD");
        assertThat(held.body().toString()).contains("data wipe");
        JsonNode w = ok(api.post("/banking/data-wipes", owner.token(), map("assetId", laptop, "method", "PURGE", "tool", "Blancco Drive Eraser",
                "mediaSerial", "SSD-S4EV-1", "performedBy", "Kofi Mensah (IT)", "witnessedBy", "Ama Owusu (Audit)", "verified", true,
                "mediaIds", List.of(document(owner))))).data();
        wipe = w.path("id").asString();
        assertThat(w.path("number").asString()).matches("WIPE-\\d{4}-00001");
        assertThat(w.path("mediaIds").size()).isEqualTo(1);
        var pdf = api.get("/banking/data-wipes/" + wipe + "/certificate", owner.token());
        assertThat(pdf.status()).isEqualTo(200);
        assertThat(pdf.raw().headers().firstValue("Content-Type").orElse("")).contains("application/pdf");
        assertThat(api.post("/banking/data-wipes", owner.token(), map("assetId", laptop, "method", "CLEAR")).error()).isEqualTo("PERFORMED_BY_REQUIRED");
        // wiped: it may leave
        ok(api.post("/asset-exits", owner.token(), map("assetId", laptop, "version", version("/assets/" + laptop, owner),
                "type", "SOLD", "reason", "Replaced", "proceeds", 500, "currency", "GHS", "counterparty", "Staff member",
                "mediaIds", List.of(document(owner)))));
        assertThat(ok(api.get("/banking/data-wipes?assetId=" + laptop, owner.token())).data().path("count").asLong()).isEqualTo(1);
    }

    @Test
    @Order(5)
    void theCisdReportTheGateAndReach() {
        var pdf = api.get("/banking/cisd-report", owner.token());
        assertThat(pdf.status()).isEqualTo(200);
        assertThat(pdf.raw().headers().firstValue("Content-Type").orElse("")).contains("application/pdf");
        var xlsx = api.get("/banking/cisd-report?format=xlsx", owner.token());
        assertThat(xlsx.status()).isEqualTo(200);
        assertThat(xlsx.raw().headers().firstValue("Content-Type").orElse("")).contains("spreadsheetml");
        assertThat(api.get("/banking/cisd-report?format=docx", owner.token()).status()).isEqualTo(400);
        // the Osu branch's manager sees none of the head office's devices or wipes
        assertThat(ok(api.get("/banking/it-assets", elsewhere.token())).data().path("devices").asInt()).isZero();
        assertThat(api.get("/banking/data-wipes/" + wipe, elsewhere.token()).status()).isEqualTo(404);
        assertThat(api.get("/banking/licences/" + licence, elsewhere.token()).status()).isEqualTo(404);
        Member plain = signUp("Plain Finance Ltd", "owner@plainfinance.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.get("/banking/it-assets", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/banking/licences", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/banking/data-wipes", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
    }

    @Test
    @Order(6)
    void withoutTheFeatureNothingIsHeldAndARefusalIsNotReplayed() {
        String phone = asset(owner, category(owner, "BANKING", "MOBILE_DEVICES"), head, "Samsung Galaxy A55", "7000", "2025-02-01", 36,
                map("serial_number", "IMEI-351000077", "data_classification", "Customer data", "encryption", true)).path("id").asString();
        // a refusal is not kept: the same key with a corrected request runs again
        var keyed = api.withHeader("Idempotency-Key", java.util.UUID.randomUUID().toString());
        Map<String, Object> wipe = map("assetId", phone, "method", "PURGE");
        assertThat(keyed.post("/banking/data-wipes", owner.token(), wipe).error()).isEqualTo("PERFORMED_BY_REQUIRED");
        assertThat(keyed.post("/banking/data-wipes", owner.token(), wipe).raw().headers().firstValue("Idempotency-Replayed")).isEmpty();
        // the Banking sector lapses: a wipe can no longer be recorded, so the phone is not held either
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "UPDATE organisation_sector SET status = 'CANCELLED' WHERE organisation_id = '" + org + "' AND sector_code = 'BANKING'");
        assertThat(api.post("/banking/data-wipes", owner.token(), map("assetId", phone, "method", "PURGE", "performedBy", "IT")).error())
                .isEqualTo("FEATURE_NOT_ENABLED");
        ok(api.post("/asset-exits", owner.token(), map("assetId", phone, "version", version("/assets/" + phone, owner),
                "type", "SOLD", "reason", "Replaced", "proceeds", 300, "currency", "GHS", "counterparty", "Staff member",
                "mediaIds", List.of(document(owner)))));
    }
}
