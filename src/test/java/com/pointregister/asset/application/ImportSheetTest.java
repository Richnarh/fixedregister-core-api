package com.pointregister.asset.application;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The import workbook: the template written and a filled-in one read back. POI only: no Spring, no database. */
class ImportSheetTest {

    @Test
    void theTemplateHasTwoHeaderRowsAndHelpSheets() throws Exception {
        byte[] xlsx = ImportSheet.template(List.of(
                new ImportSheet.Column("category", "Category", true, "The category's code", List.of("DESKS", "COMPUTERS")),
                new ImportSheet.Column("name", "Name", true, null, null),
                new ImportSheet.Column("f.seats", "Seats", false, "INTEGER", null)),
                List.of(new ImportSheet.Help("Categories", List.of("Code", "Category"), List.of(List.of("DESKS", "Furniture > Desks")))));
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet assets = wb.getSheet(ImportSheet.ASSETS);
            assertThat(assets.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Category *");
            assertThat(assets.getRow(1).getCell(2).getStringCellValue()).isEqualTo("f.seats");
            assertThat(assets.getDataValidations()).hasSize(1);
            assertThat(wb.getSheet("Categories").getRow(1).getCell(1).getStringCellValue()).isEqualTo("Furniture > Desks");
        }
        // the empty template reads as columns and no rows
        ImportSheet.Parsed empty = ImportSheet.read(xlsx);
        assertThat(empty.keys()).containsExactly("category", "name", "f.seats");
        assertThat(empty.rows()).isEmpty();
        assertThat(empty.fileErrors()).isEmpty();
    }

    @Test
    void aFilledInSheetIsReadRowByRow() throws Exception {
        byte[] xlsx = workbook(wb -> {
            Sheet s = wb.createSheet(ImportSheet.ASSETS);
            s.createRow(0).createCell(0).setCellValue("Category *");
            Row keys = s.createRow(1);
            keys.createCell(0).setCellValue("category");
            keys.createCell(1).setCellValue("Name");
            keys.createCell(2).setCellValue("acquisition_date");
            keys.createCell(3).setCellValue("f.seats");
            Row first = s.createRow(2);
            first.createCell(0).setCellValue("DESKS");
            first.createCell(1).setCellValue("Desk 1");
            var date = first.createCell(2);
            date.setCellValue(LocalDate.of(2026, 9, 1));
            var style = wb.createCellStyle();
            style.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
            date.setCellStyle(style);
            first.createCell(3).setCellValue(2);
            s.createRow(3); // empty: skipped
            Row third = s.createRow(4);
            third.createCell(1).setCellValue("Desk 2");
            third.createCell(3).setCellFormula("1+2");
        });
        ImportSheet.Parsed p = ImportSheet.read(xlsx);
        assertThat(p.keys()).containsExactly("category", "name", "acquisition_date", "f.seats");
        assertThat(p.rows()).hasSize(2);
        assertThat(p.rows().get(0).number()).isEqualTo(3);
        assertThat(p.rows().get(0).values()).containsEntry("category", "DESKS").containsEntry("acquisition_date", LocalDate.of(2026, 9, 1))
                .containsEntry("f.seats", 2.0);
        assertThat(p.rows().get(1).number()).isEqualTo(5);
        assertThat(p.rows().get(1).values()).doesNotContainKey("category");
    }

    @Test
    void whatIsWrongWithTheFileAsAWhole() throws Exception {
        assertThat(ImportSheet.read("not a workbook".getBytes()).fileErrors()).singleElement().asString().contains("could not be read");
        byte[] noKeys = workbook(wb -> wb.createSheet("Sheet1").createRow(0).createCell(0).setCellValue("Name"));
        assertThat(ImportSheet.read(noKeys).fileErrors()).singleElement().asString().contains("Row 2");
        byte[] twice = workbook(wb -> {
            Row keys = wb.createSheet(ImportSheet.ASSETS).createRow(1);
            keys.createCell(0).setCellValue("name");
            keys.createCell(1).setCellValue("name");
        });
        assertThat(ImportSheet.read(twice).fileErrors()).singleElement().asString().contains("appears twice");
    }

    private static byte[] workbook(java.util.function.Consumer<Workbook> fill) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fill.accept(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }
}
