package com.pointregister;

import com.pointregister.support.ApiClient;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Finance, end to end (Phase 7): the settings; the books every asset gets (one under the threshold not capitalised);
 * depreciation runs drafted, reviewed and posted under four eyes and in order; value adjustments; a disposal approved
 * by Finance and carried out, with its gain or loss and certificate; the general ledger mapping, the journal and its
 * export; opening balances imported from the workbook; the GRA pools; the dashboard and the reports.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FinanceFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_finance_flow");
    }

    static final YearMonth FIRST = YearMonth.now().minusMonths(2);

    Member owner;
    Member finance;
    Member admin;
    Member manager;
    String head;
    String computers;
    String laptop;
    String mouse;

    @Test
    @Order(1)
    void settingsAndTheBooksOfEachAsset() {
        owner = signUp("Finance Flow Ltd", "owner@finance.test");
        head = owner.homeBranchId();
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        finance = invite(owner, "finance@finance.test", "FINANCE", head, List.of());
        admin = invite(owner, "admin@finance.test", "ADMIN", head, List.of());
        manager = invite(owner, "manager@finance.test", "ASSET_MANAGER", head, List.of());
        long v = ok(api.get("/finance/settings", owner.token())).data().path("version").asLong();
        ok(api.put("/finance/settings", owner.token(), Map.of("version", v, "framework", "IAS16", "fyStartMonth", 1, "capThreshold", 500,
                "convention", "FULL_MONTH", "currency", "GHS", "fourEyes", true)));
        computers = category(manager, "GENERAL_BUSINESS", "COMPUTERS");
        laptop = asset(manager, computers, head, "Finance laptop", "12000", "2025-01-15", 60).path("id").asString();
        mouse = asset(manager, computers, head, "Wireless mouse", "300", "2025-01-15", 36).path("id").asString();
        JsonNode books = ok(api.get("/assets/" + laptop + "/books", finance.token())).data();
        assertThat(books.toString()).contains("ACCOUNTING").contains("TAX");
        JsonNode small = ok(api.get("/assets/" + mouse + "/books", finance.token())).data();
        for (JsonNode b : small) {
            if ("ACCOUNTING".equals(b.path("bookType").asString())) assertThat(b.path("capitalised").asBoolean()).isFalse();
        }
    }

    @Test
    @Order(2)
    void runsArePostedUnderFourEyesAndInOrder() {
        JsonNode r = ok(api.post("/depreciation-runs", finance.token(), Map.of("year", FIRST.getYear(), "month", FIRST.getMonthValue()))).data();
        String id = r.path("id").asString();
        assertThat(r.path("status").asString()).isEqualTo("DRAFT");
        assertThat(r.path("lineCount").asInt()).isGreaterThanOrEqualTo(1);
        // a catch-up line: from January 2025 to the run's month
        assertThat(ok(api.get("/depreciation-runs/" + id + "/lines", finance.token())).data().toString()).contains("CATCH_UP");
        r = ok(api.post("/depreciation-runs/" + id + "/review", finance.token(), Map.of("version", r.path("version").asLong()))).data();
        assertThat(api.post("/depreciation-runs/" + id + "/post", finance.token(), Map.of("version", r.path("version").asLong())).error())
                .isEqualTo("FOUR_EYES");
        r = ok(api.post("/depreciation-runs/" + id + "/post", owner.token(), Map.of("version", r.path("version").asLong()))).data();
        assertThat(r.path("status").asString()).isEqualTo("POSTED");
        // an earlier month cannot be run once a later one is posted
        assertThat(api.post("/depreciation-runs", finance.token(), Map.of("year", FIRST.minusMonths(1).getYear(),
                "month", FIRST.minusMonths(1).getMonthValue())).error()).isEqualTo("RUN_ORDER");
        YearMonth next = FIRST.plusMonths(1);
        JsonNode r2 = ok(api.post("/depreciation-runs", finance.token(), Map.of("year", next.getYear(), "month", next.getMonthValue()))).data();
        r2 = ok(api.post("/depreciation-runs/" + r2.path("id").asString() + "/review", finance.token(), Map.of("version", r2.path("version").asLong())))
                .data();
        ok(api.post("/depreciation-runs/" + r2.path("id").asString() + "/post", owner.token(), Map.of("version", r2.path("version").asLong())));
        JsonNode book = accounting(laptop);
        assertThat(book.path("accumulated").decimalValue().signum()).isPositive();
        assertThat(book.path("depreciatedTo").asString()).startsWith(next.toString());
        ok(api.get("/assets/" + laptop + "/books/schedule", finance.token()));
        assertThat(ok(api.get("/periods", finance.token())).data().toString()).contains("CLOSED");
    }

    @Test
    @Order(3)
    void valueAdjustments() {
        JsonNode before = accounting(laptop);
        ok(api.post("/assets/" + laptop + "/value-adjustments", finance.token(), Map.of("type", "ADDITION", "amount", 1000,
                "reason", "New battery", "mediaIds", List.of(document(finance)))));
        assertThat(accounting(laptop).path("cost").decimalValue()).isEqualByComparingTo(before.path("cost").decimalValue().add(java.math.BigDecimal.valueOf(1000)));
        java.math.BigDecimal nbv = accounting(laptop).path("nbv").decimalValue();
        ok(api.post("/assets/" + laptop + "/value-adjustments", finance.token(), Map.of("type", "IMPAIRMENT", "newValue",
                nbv.subtract(java.math.BigDecimal.valueOf(500)), "reason", "Water damage", "valuer", "Internal review",
                "mediaIds", List.of(document(finance)))));
        assertThat(accounting(laptop).path("impairment").decimalValue()).isEqualByComparingTo("500");
        // evidence is required
        assertThat(api.post("/assets/" + laptop + "/value-adjustments", finance.token(), Map.of("type", "ADDITION", "amount", 10,
                "reason", "No evidence")).error()).isEqualTo("EVIDENCE_REQUIRED");
        JsonNode adjustments = ok(api.get("/assets/" + laptop + "/value-adjustments", finance.token())).data();
        assertThat(adjustments.toString()).contains("ADDITION").contains("IMPAIRMENT");
        // an addition is recorded in each book (accounting and tax); in the accounting book once: the refused one
        // (no evidence) left nothing behind
        String accountingBook = accounting(laptop).path("bookId").asString();
        int additions = 0;
        for (JsonNode a : adjustments) {
            if ("ADDITION".equals(a.path("type").asString()) && accountingBook.equals(a.path("bookId").asString())) additions++;
        }
        assertThat(additions).as(adjustments.toString()).isEqualTo(1);
    }

    @Test
    @Order(4)
    void aDisposalIsApprovedByFinanceAndCarriedOut() {
        ok(api.post("/approval-rules", owner.token(), Map.of("subjectType", "DISPOSAL", "minValue", 1000, "level", 1, "approverRole", "FINANCE",
                "description", "Finance approves disposals of GHS 1,000 or more")));
        JsonNode d = ok(api.post("/disposals", manager.token(), Map.of("assetIds", List.of(laptop), "method", "SALE", "reason", "Replaced",
                "estimatedProceeds", 5000, "currency", "GHS", "mediaIds", List.of(document(manager))))).data();
        String id = d.path("id").asString();
        d = ok(api.post("/disposals/" + id + "/submit", manager.token(), Map.of("version", d.path("version").asLong()))).data();
        assertThat(d.path("status").asString()).isEqualTo("PENDING_APPROVAL");
        // the asset is held: no other exit while the disposal is open
        assertThat(api.post("/asset-exits", manager.token(), Map.of("assetId", laptop, "version", version("/assets/" + laptop, manager),
                "type", "SCRAPPED", "reason", "x", "mediaIds", List.of(document(manager)))).status()).isEqualTo(409);
        d = ok(api.post("/disposals/" + id + "/approve", finance.token(), Map.of("note", "Approved"))).data();
        for (int i = 0; i < 3 && "PENDING_APPROVAL".equals(d.path("status").asString()); i++) {
            for (JsonNode s : d.path("extraSteps")) {
                if (!s.path("done").asBoolean()) {
                    d = ok(api.post("/disposals/" + id + "/approve", admin.token(), Map.of("extraStep", s.path("step").asString(),
                            "reference", "MIN-1"))).data();
                }
            }
        }
        assertThat(d.path("status").asString()).isEqualTo("APPROVED");
        // proceeds and evidence are needed to carry out a sale
        assertThat(api.post("/disposals/" + id + "/execute", finance.token(), Map.of("version", d.path("version").asLong(),
                "disposalDate", LocalDate.now().toString(), "buyer", "Yaw")).status()).isEqualTo(400);
        JsonNode done = ok(api.post("/disposals/" + id + "/execute", finance.token(), Map.of("version", d.path("version").asLong(),
                "buyer", "Yaw Ofori", "disposalDate", LocalDate.now().toString(), "actualProceeds", 5200, "costs", 100,
                "mediaIds", List.of(document(finance))))).data();
        assertThat(done.path("status").asString()).isEqualTo("EXECUTED");
        assertThat(done.path("items").get(0).path("gainLoss").isNull()).isFalse();
        assertThat(ok(api.get("/assets/" + laptop, manager.token())).data().path("status").asString()).isEqualTo("DISPOSED");
        ApiClient.FileResponse certificate = api.file("/disposals/" + id + "/certificate", finance.token());
        assertThat(certificate.status()).isEqualTo(200);
        assertThat(new String(certificate.bytes(), 0, 4)).isEqualTo("%PDF");
    }

    @Test
    @Order(5)
    void theLedgerMappingJournalAndExport() {
        ok(api.put("/finance/gl-mapping", finance.token(), Map.of("version", -1, "assetCost", "1600", "accumulatedDepreciation", "1690",
                "depreciationExpense", "6100", "disposalGainLoss", "7200", "revaluationSurplus", "3100", "impairmentLoss", "6150",
                "proceedsClearing", "1290", "retainedEarnings", "3000")));
        JsonNode journal = ok(api.get("/finance/journal?size=100", finance.token())).data();
        assertThat(journal.toString()).contains("1690").contains("6100");
        JsonNode export = ok(api.post("/finance/journal-exports", finance.token(), Map.of("from", FIRST.atDay(1).toString(),
                "to", LocalDate.now().toString()))).data();
        ok(api.get("/finance/journal-exports/" + export.path("id").asString(), finance.token()));
        assertThat(ok(api.get("/finance/journal?status=exported&size=5", finance.token())).data().toString()).isNotEmpty();
    }

    @Test
    @Order(6)
    void openingBalancesFromTheWorkbook() throws IOException {
        JsonNode old = asset(manager, computers, head, "Server from the old system", "40000", "2022-03-01", 60);
        ApiClient.FileResponse template = api.file("/finance/opening-balances/template", finance.token());
        assertThat(template.status()).isEqualTo(200);
        YearMonth cut = FIRST.plusMonths(1);
        byte[] xlsx;
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template.bytes()));
             var out = new ByteArrayOutputStream()) {
            var sheet = wb.getSheet("Assets");
            Map<String, Integer> col = new HashMap<>();
            for (var cell : sheet.getRow(1)) col.put(cell.getStringCellValue().trim(), cell.getColumnIndex());
            var row = sheet.createRow(2);
            row.createCell(col.get("asset_code")).setCellValue(old.path("code").asString());
            row.createCell(col.get("cost")).setCellValue(40000);
            row.createCell(col.get("in_service_date")).setCellValue("2022-03-01");
            row.createCell(col.get("method")).setCellValue("STRAIGHT_LINE");
            row.createCell(col.get("life_months")).setCellValue(60);
            row.createCell(col.get("accumulated")).setCellValue(30000);
            row.createCell(col.get("last_period")).setCellValue(cut.toString());
            // last year's written-down value of the computers' pool
            var pools = wb.getSheet("Pools");
            Map<String, Integer> pc = new HashMap<>();
            for (var cell : pools.getRow(1)) pc.put(cell.getStringCellValue().trim(), cell.getColumnIndex());
            var pool = pools.createRow(2);
            pool.createCell(pc.get("gra_class")).setCellValue("CLASS_1");
            pool.createCell(pc.get("year")).setCellValue(LocalDate.now().getYear() - 1);
            pool.createCell(pc.get("wdv")).setCellValue(20000);
            wb.write(out);
            xlsx = out.toByteArray();
        }
        JsonNode ticket = ok(api.post("/finance/opening-balances/upload-url", finance.token(), Map.of("size", xlsx.length))).data();
        assertThat(ApiClient.upload(ticket.path("url").asString(), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx))
                .isEqualTo(200);
        JsonNode job = ok(api.post("/finance/opening-balances", finance.token(), Map.of("key", ticket.path("key").asString(),
                "fileName", "opening.xlsx", "cutOver", cut.toString(), "trialCost", 40000, "trialAccumulated", 30000))).data();
        assertThat(job.path("status").asString()).as(job.toString()).isEqualTo("VALIDATED");
        assertThat(job.path("matchesTrialBalance").asBoolean()).isTrue();
        JsonNode imported = ok(api.post("/finance/opening-balances/" + job.path("id").asString() + "/commit", finance.token(),
                Map.of("version", job.path("version").asLong()))).data();
        assertThat(imported.path("status").asString()).isEqualTo("IMPORTED");
        JsonNode book = accounting(old.path("id").asString());
        assertThat(book.path("accumulated").decimalValue()).isEqualByComparingTo("30000");
        // a second import of the same asset is refused in the report
        JsonNode again = ok(api.post("/finance/opening-balances", finance.token(), Map.of("key", reupload(xlsx), "fileName", "again.xlsx",
                "cutOver", cut.toString()))).data();
        assertThat(again.path("status").asString()).isEqualTo("INVALID");
    }

    @Test
    @Order(7)
    void poolsDashboardAndReports() {
        JsonNode pools = ok(api.get("/tax/pools", finance.token())).data();
        assertThat(pools.size()).isGreaterThan(0);
        String class1 = null;
        for (JsonNode p : pools) if ("CLASS_1".equals(p.path("graClass").asString())) class1 = p.path("id").asString();
        assertThat(class1).isNotNull();
        // the year imported with the opening balances computes
        JsonNode year = ok(api.post("/tax/pools/" + class1 + "/years/" + (LocalDate.now().getYear() - 1), finance.token(),
                Map.of("finalise", false))).data();
        assertThat(year.toString()).contains("20000");
        JsonNode dashboard = ok(api.get("/finance/dashboard", finance.token())).data();
        assertThat(dashboard.path("books").size()).isGreaterThan(0);
        String from = FIRST.atDay(1).toString();
        String to = LocalDate.now().toString();
        for (String type : List.of("schedule", "depreciation", "nbv-register", "additions-disposals", "non-capitalised", "reconciliation", "forecast")) {
            ApiClient.FileResponse f = api.file("/reports/finance/" + type + "?format=xlsx&from=" + from + "&to=" + to, finance.token());
            assertThat(f.status()).as(type).isEqualTo(200);
        }
        ApiClient.FileResponse pdf = api.file("/reports/finance/schedule?format=pdf&from=" + from + "&to=" + to, finance.token());
        assertThat(pdf.status()).isEqualTo(200);
        assertThat(new String(pdf.bytes(), 0, 4)).isEqualTo("%PDF");
        // a field officer has no finance view
        Member officer = invite(owner, "officer@finance.test", "FIELD_OFFICER", head, List.of(head));
        assertThat(api.get("/finance/dashboard", officer.token()).status()).isEqualTo(403);
    }

    private JsonNode accounting(String assetId) {
        for (JsonNode b : ok(api.get("/assets/" + assetId + "/books", finance.token())).data()) {
            if ("ACCOUNTING".equals(b.path("bookType").asString())) return b;
        }
        throw new AssertionError("no accounting book for " + assetId);
    }

    private String reupload(byte[] xlsx) {
        JsonNode ticket = ok(api.post("/finance/opening-balances/upload-url", finance.token(), Map.of("size", xlsx.length))).data();
        ApiClient.upload(ticket.path("url").asString(), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx);
        return ticket.path("key").asString();
    }
}
