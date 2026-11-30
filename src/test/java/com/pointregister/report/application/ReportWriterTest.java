package com.pointregister.report.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.exception.ApiError;
import com.pointregister.records.PagedResult;
import com.pointregister.report.application.ReportDocument.Fact;
import com.pointregister.report.application.ReportDocument.TableBuilder;
import com.pointregister.report.application.ReportWriter.Format;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportWriterTest {

    private ReportDocument register(int rows) {
        TableBuilder t = new TableBuilder("Assets").text("Code", 12).text("Name", 24).number("Cost", 12).text("Acquired", 10);
        for (int i = 0; i < rows; i++) t.rowAt(i % 3, "DESK-" + i, i == 0 ? "=HYPERLINK(\"x\")" : "Desk ☃ " + i, new BigDecimal("1200.50"),
                LocalDate.of(2026, 1, 15));
        return new ReportDocument("Asset register", "Accra Academy", List.of(new Fact("As at", "2026-10-31")), List.of(t.build()));
    }

    @Test
    void excelHasRealNumbersAndDatesAndNoFormulasFromData() throws Exception {
        byte[] xlsx = ReportWriter.write(register(3), Format.XLSX);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var sheet = wb.getSheet("Assets");
            assertThat(sheet).isNotNull();
            // title, one fact, a blank row, then the header
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).isEqualTo("Code");
            var first = sheet.getRow(4);
            // text stays text: a string cell is never a formula in Excel
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo("=HYPERLINK(\"x\")");
            assertThat(first.getCell(1).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.STRING);
            assertThat(first.getCell(2).getNumericCellValue()).isEqualTo(1200.50);
            assertThat(first.getCell(3).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(LocalDate.of(2026, 1, 15));
            // a deeper tree level is indented
            assertThat(sheet.getRow(5).getCell(0).getStringCellValue()).isEqualTo("  DESK-1");
        }
    }

    @Test
    void sheetNamesAreValidAndUnique() {
        Set<String> used = new HashSet<>();
        assertThat(ReportWriter.sheetName("Lines: [x]/y?", used)).isEqualTo("Lines   x  y");
        assertThat(ReportWriter.sheetName("A".repeat(40), used)).hasSize(31);
        assertThat(ReportWriter.sheetName("A".repeat(40), used)).hasSize(31).endsWith(" (2)");
        assertThat(ReportWriter.sheetName("", used)).isEqualTo("Sheet");
    }

    @Test
    void aLongPdfRepeatsItsHeaderOnEveryPageAndSaysWhatItLeftOut() throws Exception {
        byte[] pdf = ReportWriter.write(register(ReportWriter.PDF_MAX_ROWS + 5), Format.PDF);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(50);
            String last = new PDFTextStripper() {{ setStartPage(doc.getNumberOfPages()); }}.getText(doc);
            assertThat(last).contains("Code").contains("5 more rows").contains("Page " + doc.getNumberOfPages());
            String first = new PDFTextStripper() {{ setEndPage(1); }}.getText(doc);
            assertThat(first).contains("Asset register").contains("As at").contains("Desk ? 1");
        }
    }

    @Test
    void aPassportPdfDrawsItsQrCodeAndSkipsAPhotoItCannotRead() throws Exception {
        ReportDocument d = new ReportDocument("Asset passport: Desk", "Org", List.of(new Fact("Code", "DESK-1")),
                List.of(new TableBuilder("History").text("Event", 20).build()), "not an image".getBytes(StandardCharsets.UTF_8),
                "https://app.pointregister.com/scan/DESK-1?o=ORG-ABC123");
        try (PDDocument doc = Loader.loadPDF(ReportWriter.write(d, Format.PDF))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(doc)).contains("DESK-1").contains("Nothing to show.");
        }
    }

    @Test
    void onlyAModestPngOrJpegIsDecoded() throws Exception {
        assertThat(ReportWriter.drawable("not an image".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThat(ReportWriter.drawable(png(10, 10))).isTrue();
        // a huge image's header alone tells: it is never decoded
        assertThat(ReportWriter.drawable(png(ReportWriter.MAX_PHOTO_SIDE + 1, 1))).isFalse();
    }

    private static byte[] png(int w, int h) throws Exception {
        var image = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_BYTE_BINARY);
        var out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void formatsAndRowShapes() {
        assertThat(Format.of(null)).isEqualTo(Format.PDF);
        assertThat(Format.of(" EXCEL ")).isEqualTo(Format.XLSX);
        assertThat(Format.of("csv")).isNull();
        assertThatThrownBy(() -> new TableBuilder("x").text("A", 1).row("a", "b").build()).isInstanceOf(IllegalArgumentException.class);
        assertThat(ReportDocument.text(new BigDecimal("1234.5"))).isEqualTo("1,234.50");
        assertThat(ReportDocument.text(OffsetDateTime.of(2026, 11, 30, 9, 5, 0, 0, ZoneOffset.UTC))).isEqualTo("2026-11-30 09:05");
        assertThat(ReportDocument.text(true)).isEqualTo("Yes");
    }

    @Test
    void csvQuotesAndGuardsFormulas() throws Exception {
        assertThat(ExportCsv.cell(null)).isEmpty();
        assertThat(ExportCsv.cell("plain")).isEqualTo("plain");
        assertThat(ExportCsv.cell("a,b")).isEqualTo("\"a,b\"");
        assertThat(ExportCsv.cell("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(ExportCsv.cell("=1+1")).isEqualTo("'=1+1");
        assertThat(ExportCsv.cell("-5")).isEqualTo("'-5");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExportCsv.bom(out);
        ExportCsv.row(out, List.of("id", "line\nbreak"));
        String s = out.toString(StandardCharsets.UTF_8);
        assertThat(s).startsWith("﻿id,\"line\nbreak\"\r\n");
    }

    @Test
    void reportNamesMoneyAndLabels() {
        assertThat(ReportService.Type.of("by-branch")).isEqualTo(ReportService.Type.BY_BRANCH);
        assertThat(ReportService.Type.of("AUDIT_PACK")).isEqualTo(ReportService.Type.AUDIT_PACK);
        assertThatThrownBy(() -> ReportService.Type.of("asset-flow")).isInstanceOf(ApiError.class)
                .hasFieldOrPropertyWithValue("details", "REPORT_NOT_FOUND");
        assertThat(ReportService.money(Map.of("USD", new BigDecimal("40"), "GHS", new BigDecimal("1200")))).isEqualTo("GHS 1,200.00; USD 40.00");
        assertThat(ReportService.money(Map.of())).isEqualTo("-");
        assertThat(ReportService.label("WITH_THIRD_PARTY")).isEqualTo("With third party");
        assertThat(ExportWorker.safeName("../../etc/passwd")).isEqualTo("_.._etc_passwd");
        assertThat(ExportWorker.safeName("receipt 1.pdf")).isEqualTo("receipt 1.pdf");
        assertThat(ExportWorker.safeName(null)).isEqualTo("file");
    }

    @Test
    void allPagesAreReadAndAReportIsNeverCutShort() {
        List<Integer> two = ReportService.all(page -> new PagedResult<>(page.getPageNumber() == 0 ? List.of(1, 2) : List.of(3), page.getPageNumber(),
                100, 3, 2));
        assertThat(two).containsExactly(1, 2, 3);
        assertThatThrownBy(() -> ReportService.all(page -> new PagedResult<>(Collections.nCopies(100, 1), page.getPageNumber(), 100,
                1_000_000, 10_000))).hasFieldOrPropertyWithValue("details", "TOO_MANY_ROWS");
    }

    @Test
    void thePassportListsWhatEachEventChanged() {
        var json = JsonMapper.builder().build();
        var moved = new AssetService.EventView(UUID.randomUUID(), 4, "MOVEMENT_RECEIVED", OffsetDateTime.now(), "USER", null, "a@b.c",
                json.readTree("{\"movementNumber\":\"MV-2026-00042\",\"changes\":{\"status\":[\"IN_TRANSIT\",\"IN_USE\"],\"locationId\":[null,\"x\"]}}"));
        assertThat(PassportService.changes(moved)).isEqualTo("status: IN_TRANSIT -> IN_USE; locationId: - -> x; movement MV-2026-00042");
        var edited = new AssetService.EventView(UUID.randomUUID(), 2, "UPDATED", OffsetDateTime.now(), "USER", null, "a@b.c",
                json.readTree("{\"name\":[\"Desk\",\"Teacher desk\"]}"));
        assertThat(PassportService.changes(edited)).isEqualTo("name: Desk -> Teacher desk");
    }
}
