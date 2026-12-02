package com.pointregister;

import com.pointregister.support.ApiClient;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Transfers between organisations, end to end (Phase 4): two verified organisations; a sale drafted, its items set,
 * submitted and approved by someone other than the requester; the receiver maps and accepts it; the sender scans the
 * assets out, the receiver scans them in; the asset is on the receiver's register and has left the sender's; the
 * certificate prints for both sides and its public check works; a draft stays the sender's alone; a rejection frees
 * the asset.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TransferFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_transfer_flow");
    }

    Member senderOwner;
    Member senderAdmin;
    Member receiverOwner;
    String codeB;
    String asset;
    String assetCode;
    String transfer;

    @Test
    @Order(1)
    void twoVerifiedOrganisations() {
        senderOwner = signUp("Sender Co", "owner@sender.test");
        receiverOwner = signUp("Receiver Co", "owner@receiver.test");
        senderAdmin = invite(senderOwner, "admin@sender.test", "ADMIN", senderOwner.homeBranchId(), List.of());
        for (Member m : List.of(senderOwner, receiverOwner)) {
            ok(api.post("/organisation/sectors", m.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        }
        TestDatabases.exec(dbUrl, "UPDATE organisation SET verification_status = 'VERIFIED'");
        codeB = ok(api.get("/organisation", receiverOwner.token())).data().path("code").asString();
        JsonNode a = asset(senderOwner, category(senderOwner, "GENERAL_BUSINESS", "COMPUTERS"), senderOwner.homeBranchId(), "Laptop for sale",
                "6500", "2024-05-01", 48);
        asset = a.path("id").asString();
        assetCode = a.path("code").asString();
        // the receiver finds the sender in the directory once both are listed
        assertThat(ok(api.get("/organisations/lookup?code=" + codeB, senderOwner.token())).data().path("name").asString()).isEqualTo("Receiver Co");
    }

    @Test
    @Order(2)
    void aSaleIsDraftedSubmittedAndApproved() {
        JsonNode t = ok(api.post("/org-transfers", senderOwner.token(), Map.of("receiverCode", codeB, "senderBranchId", senderOwner.homeBranchId(),
                "reason", "SALE", "handoverMode", "SCAN", "price", 2000, "currency", "GHS", "terms", "Paid on collection"))).data();
        transfer = t.path("id").asString();
        assertThat(t.path("status").asString()).isEqualTo("DRAFT");
        // a draft is the sender's alone
        assertThat(api.get("/org-transfers/" + transfer, receiverOwner.token()).status()).isEqualTo(404);
        t = ok(api.put("/org-transfers/" + transfer + "/items", senderOwner.token(), Map.of("version", t.path("version").asLong(),
                "items", List.of(Map.of("assetId", asset, "specifications", true, "cost", true, "maintenance", true))))).data();
        t = ok(api.post("/org-transfers/" + transfer + "/submit", senderOwner.token(), Map.of("version", t.path("version").asLong()))).data();
        assertThat(t.path("status").asString()).isEqualTo("PENDING_SENDER_APPROVAL");
        // the asset is held while the transfer is open: it cannot be handed out
        assertThat(api.post("/assets/" + asset + "/assign", senderOwner.token(), Map.of("version", version("/assets/" + asset, senderOwner),
                "membershipId", senderAdmin.membershipId())).status()).isEqualTo(409);
        // the requester does not approve their own transfer
        assertThat(api.post("/org-transfers/" + transfer + "/approve", senderOwner.token(), Map.of("version", t.path("version").asLong())).error())
                .isEqualTo("SELF_APPROVAL");
        t = ok(api.post("/org-transfers/" + transfer + "/approve", senderAdmin.token(), Map.of("version", t.path("version").asLong(),
                "note", "Agreed"))).data();
        assertThat(t.path("status").asString()).isEqualTo("PENDING_RECEIVER");
    }

    @Test
    @Order(3)
    void theReceiverMapsAndAccepts() {
        JsonNode preview = ok(api.get("/org-transfers/" + transfer + "/preview", receiverOwner.token())).data();
        assertThat(preview.path("items").size()).isEqualTo(1);
        String category = category(receiverOwner, "GENERAL_BUSINESS", "COMPUTERS");
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode i : preview.path("items")) {
            items.add(Map.of("itemId", i.path("id").asString(), "categoryId", category, "generateCode", true));
        }
        JsonNode mapped = ok(api.put("/org-transfers/" + transfer + "/mapping", receiverOwner.token(), Map.of("version",
                preview.path("transfer").path("version").asLong(), "branchId", receiverOwner.homeBranchId(), "items", items))).data();
        JsonNode accepted = ok(api.post("/org-transfers/" + transfer + "/accept", receiverOwner.token(), Map.of("version",
                mapped.path("transfer").path("version").asLong(), "note", "Collect on Friday"))).data();
        assertThat(accepted.path("transfer").path("status").asString()).isEqualTo("ACCEPTED");
    }

    @Test
    @Order(4)
    void scannedOutAndScannedIn() {
        JsonNode items = ok(api.get("/org-transfers/" + transfer + "/items", senderOwner.token())).data();
        List<Map<String, Object>> scans = new ArrayList<>();
        for (JsonNode i : items) scans.add(Map.of("itemId", i.path("id").asString(), "code", assetCode, "condition", "GOOD"));
        JsonNode sent = ok(api.post("/org-transfers/" + transfer + "/dispatch", senderOwner.token(), Map.of("version",
                version("/org-transfers/" + transfer, senderOwner), "items", scans, "carrier", "Courier"))).data();
        assertThat(sent.path("status").asString()).isEqualTo("IN_TRANSIT");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (JsonNode i : items) lines.add(Map.of("itemId", i.path("id").asString(), "outcome", "RECEIVED", "condition", "GOOD"));
        JsonNode done = ok(api.post("/org-transfers/" + transfer + "/receive", receiverOwner.token(), Map.of("version",
                version("/org-transfers/" + transfer, receiverOwner), "items", lines))).data();
        assertThat(done.path("status").asString()).isEqualTo("COMPLETED");
    }

    @Test
    @Order(5)
    void theAssetChangedRegistersAndTheCertificateIsChecked() {
        assertThat(ok(api.get("/assets/" + asset, senderOwner.token())).data().path("status").asString()).isEqualTo("TRANSFERRED_OUT");
        JsonNode theirs = ok(api.get("/assets?q=Laptop", receiverOwner.token())).data().path("pageResult");
        assertThat(theirs.toString()).contains("Laptop for sale");
        // the sender's asset id is not the receiver's: a new asset, out of the sender's reach
        assertThat(api.get("/assets/" + asset, receiverOwner.token()).status()).isEqualTo(404);
        for (Member side : List.of(senderOwner, receiverOwner)) {
            ApiClient.FileResponse pdf = api.file("/org-transfers/" + transfer + "/certificate", side.token());
            assertThat(pdf.status()).isEqualTo(200);
            assertThat(new String(pdf.bytes(), 0, 4)).isEqualTo("%PDF");
        }
        String publicCode = ok(api.get("/org-transfers/" + transfer, senderOwner.token())).data().path("publicCode").asString();
        JsonNode check = ok(api.get("/public/verify/transfer/" + publicCode, null)).data();
        assertThat(check.toString()).contains("Sender Co").contains("Receiver Co");
        assertThat(api.get("/public/verify/transfer/NOPE-NOPE", null).status()).isEqualTo(404);
        assertThat(ok(api.get("/org-transfers/" + transfer + "/events", receiverOwner.token())).data().size()).isGreaterThan(0);
    }

    @Test
    @Order(6)
    void aRejectedTransferFreesTheAsset() {
        String other = asset(senderOwner, category(senderOwner, "GENERAL_BUSINESS", "COMPUTERS"), senderOwner.homeBranchId(), "Printer to donate",
                "1500", "2023-01-01", 60).path("id").asString();
        JsonNode t = ok(api.post("/org-transfers", senderOwner.token(), Map.of("receiverCode", codeB, "senderBranchId", senderOwner.homeBranchId(),
                "reason", "DONATION", "handoverMode", "SCAN"))).data();
        String id = t.path("id").asString();
        t = ok(api.put("/org-transfers/" + id + "/items", senderOwner.token(), Map.of("version", t.path("version").asLong(),
                "items", List.of(Map.of("assetId", other))))).data();
        t = ok(api.post("/org-transfers/" + id + "/submit", senderOwner.token(), Map.of("version", t.path("version").asLong()))).data();
        ok(api.post("/org-transfers/" + id + "/approve", senderAdmin.token(), Map.of("version", t.path("version").asLong())));
        ok(api.post("/org-transfers/" + id + "/reject", receiverOwner.token(), Map.of("version", version("/org-transfers/" + id, receiverOwner),
                "note", "We have enough printers")));
        assertThat(ok(api.get("/org-transfers/" + id, senderOwner.token())).data().path("status").asString()).isEqualTo("REJECTED");
        ok(api.post("/assets/" + other + "/condition", senderOwner.token(), Map.of("version", version("/assets/" + other, senderOwner),
                "condition", "GOOD")));
    }
}
