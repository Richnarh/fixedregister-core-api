package com.pointregister.report.application;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Writes a {@link ReportDocument} as an Excel workbook (a sheet per table, headers frozen, numbers and dates as real
 * cells, streamed so large registers stay small in memory) or as a PDF in the house JasperReports design
 * ({@link JasperPdf}). Pure: no database, no Spring.
 */
public final class ReportWriter {
    /** Most rows a PDF table prints; the Excel workbook has no such limit. Past it the PDF says so. */
    public static final int PDF_MAX_ROWS = JasperPdf.MAX_ROWS;

    public enum Format {
        PDF("application/pdf", "pdf"),
        XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx");

        public final String contentType;
        public final String extension;

        Format(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }

        /** pdf (default), xlsx or excel, ignoring case; null for anything else. */
        public static Format of(String s) {
            if (s == null || s.isBlank()) return PDF;
            return switch (s.strip().toLowerCase(Locale.ROOT)) {
                case "pdf" -> PDF;
                case "xlsx", "excel" -> XLSX;
                default -> null;
            };
        }
    }

    private ReportWriter() {
    }

    public static byte[] write(ReportDocument d, Format format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(d, format, out);
        return out.toByteArray();
    }

    public static void write(ReportDocument d, Format format, OutputStream out) {
        try {
            if (format == Format.XLSX) xlsx(d, out);
            else out.write(JasperPdf.render(d));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- Excel

    private static void xlsx(ReportDocument d, OutputStream out) throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200)) {
            CellStyle header = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            header.setFont(bold);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
            CellStyle date = wb.createCellStyle();
            date.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
            CellStyle stamp = wb.createCellStyle();
            stamp.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd hh:mm"));
            Set<String> names = new HashSet<>();
            for (ReportDocument.Table t : d.tables()) {
                SXSSFSheet sheet = wb.createSheet(sheetName(t.name(), names));
                int r = 0;
                Row title = sheet.createRow(r++);
                title.createCell(0).setCellValue(d.title() + (d.tables().size() > 1 ? " - " + t.name() : ""));
                title.getCell(0).setCellStyle(header);
                for (ReportDocument.Fact f : d.facts()) {
                    Row fr = sheet.createRow(r++);
                    fr.createCell(0).setCellValue(f.label());
                    fr.createCell(1).setCellValue(f.value());
                }
                r++;
                int headerRow = r;
                Row h = sheet.createRow(r++);
                for (int c = 0; c < t.columns().size(); c++) {
                    Cell cell = h.createCell(c);
                    cell.setCellValue(t.columns().get(c).header());
                    cell.setCellStyle(header);
                }
                for (int i = 0; i < t.rows().size(); i++) {
                    Row row = sheet.createRow(r++);
                    List<Object> values = t.rows().get(i);
                    for (int c = 0; c < values.size(); c++) {
                        Object v = values.get(c);
                        if (v == null) continue;
                        Cell cell = row.createCell(c);
                        if (v instanceof BigDecimal b) {
                            cell.setCellValue(b.doubleValue());
                            cell.setCellStyle(money);
                        } else if (v instanceof Number n) {
                            cell.setCellValue(n.doubleValue());
                        } else if (v instanceof LocalDate ld) {
                            cell.setCellValue(ld);
                            cell.setCellStyle(date);
                        } else if (v instanceof OffsetDateTime t2) {
                            cell.setCellValue(t2.toLocalDateTime());
                            cell.setCellStyle(stamp);
                        } else {
                            String s = ReportDocument.text(v);
                            if (c == 0 && t.indentOf(i) > 0) s = "  ".repeat(t.indentOf(i)) + s;
                            // a string cell is never evaluated: written as it is (CSV is where the guard matters)
                            cell.setCellValue(s);
                        }
                    }
                }
                sheet.createFreezePane(0, headerRow + 1);
                for (int c = 0; c < t.columns().size(); c++) {
                    sheet.setColumnWidth(c, Math.min(255, Math.max(10, (int) (t.columns().get(c).width() * 1.6f))) * 256);
                }
            }
            if (d.tables().isEmpty()) wb.createSheet("Report");
            wb.write(out);
            wb.dispose();
        }
    }

    /** Excel sheet names: at most 31 characters, none of []:*?/\, unique in the workbook. */
    static String sheetName(String name, Set<String> used) {
        String base = name == null || name.isBlank() ? "Sheet" : name.replaceAll("[\\[\\]:*?/\\\\]", " ").strip();
        if (base.length() > 31) base = base.substring(0, 31).strip();
        String n = base;
        for (int i = 2; used.contains(n.toLowerCase(Locale.ROOT)); i++) {
            String suffix = " (" + i + ")";
            n = (base.length() + suffix.length() > 31 ? base.substring(0, 31 - suffix.length()) : base) + suffix;
        }
        used.add(n.toLowerCase(Locale.ROOT));
        return n;
    }

    /** A cell starting with =, +, - or @ would run as a formula when opened: such text gets a leading apostrophe. */
    static String safeText(String s) {
        if (s.isEmpty()) return s;
        char c = s.charAt(0);
        return c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r' ? "'" + s : s;
    }

    // ---- photos

    /** Largest photo (pixels a side) a PDF decodes: a bigger one could take gigabytes once decoded. */
    static final int MAX_PHOTO_SIDE = 4000;

    /** Whether the image's header says it is a PNG or JPEG small enough to decode; read without decoding the pixels. */
    static boolean drawable(byte[] bytes) {
        try (var in = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            if (in == null) return false;
            var readers = javax.imageio.ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(in, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("png") && !format.equals("jpeg")) return false;
                return reader.getWidth(0) <= MAX_PHOTO_SIDE && reader.getHeight(0) <= MAX_PHOTO_SIDE;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
