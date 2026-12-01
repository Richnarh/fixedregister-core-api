package com.pointregister.finance.application;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

/**
 * The opening balance workbook: an Assets sheet (one row per asset: its code, cost, date in service, method, life,
 * rate, residual, accumulated depreciation and last month depreciated) and a Pools sheet (one row per GRA pool: class,
 * operation, year of assessment and written-down value). Row 1 holds the labels people read, row 2 the column keys,
 * data starts on row 3. Pure: no database.
 */
public final class OpeningSheet {
    public static final String ASSETS = "Assets";
    public static final String POOLS = "Pools";
    public static final int FIRST_DATA_ROW = 3;
    public static final int MAX_ROWS = 10_000;

    static final List<String[]> ASSET_COLUMNS = List.of(
            new String[]{"asset_code", "Asset code *", "The asset's code (or tag code) on the register"},
            new String[]{"cost", "Cost *", "The cost carried in the books"},
            new String[]{"in_service_date", "Date in service *", "yyyy-mm-dd"},
            new String[]{"method", "Method", "STRAIGHT_LINE, REDUCING_BALANCE, UNITS_OF_PRODUCTION or NONE; the category's when empty"},
            new String[]{"life_months", "Useful life (months)", "Straight line: the whole life"},
            new String[]{"annual_rate", "Annual rate (%)", "Reducing balance"},
            new String[]{"residual", "Residual value", "0 when empty"},
            new String[]{"accumulated", "Accumulated depreciation *", "To the cut-over"},
            new String[]{"last_period", "Last month depreciated", "yyyy-mm; the cut-over month when empty"});
    static final List<String[]> POOL_COLUMNS = List.of(
            new String[]{"gra_class", "GRA class *", "CLASS_1 to CLASS_5, MINING or PETROLEUM"},
            new String[]{"operation", "Operation", "Mining or petroleum: the operation's name"},
            new String[]{"year", "Year of assessment *", "The year it starts in (the financial year)"},
            new String[]{"wdv", "Written-down value *", "At the start of that year"});

    private OpeningSheet() {
    }

    /** One data row: its sheet, its spreadsheet number and its non-empty cells by key (text, Double or LocalDate). */
    public record Row(String sheet, int number, Map<String, Object> values) {
    }

    public record Parsed(List<Row> assets, List<Row> pools, List<String> fileErrors) {
    }

    public static byte[] template() {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            CellStyle grey = wb.createCellStyle();
            Font small = wb.createFont();
            small.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
            small.setFontHeightInPoints((short) 8);
            grey.setFont(small);
            CellStyle text = wb.createCellStyle();
            text.setDataFormat(wb.createDataFormat().getFormat("@"));
            sheet(wb, ASSETS, ASSET_COLUMNS, bold, grey, text);
            sheet(wb, POOLS, POOL_COLUMNS, bold, grey, text);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not write the opening balance template", e);
        }
    }

    private static void sheet(Workbook wb, String name, List<String[]> columns, CellStyle bold, CellStyle grey, CellStyle text) {
        Sheet s = wb.createSheet(name);
        org.apache.poi.ss.usermodel.Row labels = s.createRow(0);
        org.apache.poi.ss.usermodel.Row keys = s.createRow(1);
        Drawing<?> drawing = s.createDrawingPatriarch();
        CreationHelper factory = wb.getCreationHelper();
        for (int i = 0; i < columns.size(); i++) {
            String[] c = columns.get(i);
            Cell label = labels.createCell(i);
            label.setCellValue(c[1]);
            label.setCellStyle(bold);
            keys.createCell(i).setCellValue(c[0]);
            keys.getCell(i).setCellStyle(grey);
            ClientAnchor anchor = factory.createClientAnchor();
            anchor.setCol1(i);
            anchor.setCol2(i + 3);
            anchor.setRow1(0);
            anchor.setRow2(4);
            Comment comment = drawing.createCellComment(anchor);
            comment.setString(factory.createRichTextString(c[2]));
            label.setCellComment(comment);
            s.setColumnWidth(i, Math.max(14, c[1].length() + 4) * 256);
            // codes and months stay text
            if (c[0].equals("asset_code") || c[0].equals("last_period")) s.setDefaultColumnStyle(i, text);
        }
        s.createFreezePane(0, 2);
    }

    /** Reads both sheets; a missing Pools sheet is no pools. File errors: not a workbook, no Assets sheet, too many rows. */
    public static Parsed read(byte[] xlsx) {
        List<String> errors = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            Sheet assets = wb.getSheet(ASSETS);
            if (assets == null) return new Parsed(List.of(), List.of(), List.of("The workbook has no Assets sheet: start from the template."));
            List<Row> a = rows(assets, ASSETS, errors);
            Sheet pools = wb.getSheet(POOLS);
            List<Row> p = pools == null ? List.of() : rows(pools, POOLS, errors);
            return new Parsed(a, p, errors);
        } catch (IOException | RuntimeException e) {
            return new Parsed(List.of(), List.of(), List.of("The file could not be read as an Excel workbook (.xlsx)."));
        }
    }

    private static List<Row> rows(Sheet sheet, String name, List<String> errors) {
        org.apache.poi.ss.usermodel.Row keyRow = sheet.getRow(1);
        List<String> keys = new ArrayList<>();
        int width = keyRow == null ? 0 : Math.max(0, keyRow.getLastCellNum());
        for (int i = 0; i < width; i++) {
            Object v = value(keyRow.getCell(i));
            keys.add(v == null ? null : v.toString().trim().toLowerCase(Locale.ROOT));
        }
        if (keys.stream().noneMatch(Objects::nonNull)) {
            errors.add("Row 2 of the " + name + " sheet must hold the column keys: start from the template.");
            return List.of();
        }
        List<Row> out = new ArrayList<>();
        for (int r = FIRST_DATA_ROW - 1; r <= sheet.getLastRowNum(); r++) {
            org.apache.poi.ss.usermodel.Row row = sheet.getRow(r);
            if (row == null) continue;
            Map<String, Object> values = new LinkedHashMap<>();
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i) == null) continue;
                Object v = value(row.getCell(i));
                if (v != null) values.put(keys.get(i), v);
            }
            if (values.isEmpty()) continue;
            if (out.size() == MAX_ROWS) {
                errors.add("At most " + MAX_ROWS + " rows per sheet: split the file.");
                break;
            }
            out.add(new Row(name, r + 1, values));
        }
        return out;
    }

    static Object value(Cell cell) {
        if (cell == null) return null;
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> {
                String s = cell.getStringCellValue();
                yield s == null || s.isBlank() ? null : s.trim();
            }
            case NUMERIC -> DateUtil.isCellDateFormatted(cell) ? cell.getLocalDateTimeCellValue().toLocalDate() : (Object) cell.getNumericCellValue();
            default -> null;
        };
    }
}
