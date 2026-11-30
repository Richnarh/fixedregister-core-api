package com.pointregister.report.application;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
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
 * cells, streamed so large registers stay small in memory) or as an A4 landscape PDF (each table with its header
 * repeated on every page, numbered pages). Pure: no database, no Spring.
 */
public final class ReportWriter {
    /** Most rows a PDF table prints; the Excel workbook has no such limit. Past it the PDF says so. */
    public static final int PDF_MAX_ROWS = 5000;

    private static final float MM = 72f / 25.4f;
    private static final float MARGIN = 12 * MM;
    private static final float ROW = 12f;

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
            else pdf(d, out);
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

    // ---- PDF

    private static void pdf(ReportDocument d, OutputStream out) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            pdf.getDocumentInformation().setCreator("Point Register");
            pdf.getDocumentInformation().setTitle(d.title());
            PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
            float width = size.getWidth() - 2 * MARGIN;
            Page p = new Page(pdf, size, regular, d.title());
            float y = p.top;
            // a photo and a QR code at the top right; the facts keep to their left
            float box = 36 * MM, right = size.getWidth() - MARGIN, imagesBottom = y;
            if (d.qrPayload() != null) {
                drawMatrix(p.cs, qr(d.qrPayload()), right - box, y - box, box);
                right -= box + 4 * MM;
                imagesBottom = y - box;
            }
            if (d.photo() != null && drawable(d.photo())) {
                try {
                    var image = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(pdf, d.photo(), "photo");
                    float scale = Math.min(box / image.getWidth(), box / image.getHeight());
                    float w = image.getWidth() * scale, h = image.getHeight() * scale;
                    p.cs.drawImage(image, right - w, y - h, w, h);
                    right -= box + 4 * MM;
                    imagesBottom = Math.min(imagesBottom, y - h);
                } catch (IOException | IllegalArgumentException e) {
                    // a photo the PDF cannot draw is left out, not an error
                }
            }
            float textWidth = right - MARGIN;
            text(p.cs, regular, 9, d.organisation(), MARGIN, y - 9, textWidth);
            text(p.cs, bold, 16, d.title(), MARGIN, y - 27, textWidth);
            y -= 40;
            for (ReportDocument.Fact f : d.facts()) {
                text(p.cs, bold, 8, f.label(), MARGIN, y, 90);
                text(p.cs, regular, 9, f.value(), MARGIN + 95, y, textWidth - 95);
                y -= 12;
            }
            y = Math.min(y, imagesBottom - 4) - 6;
            for (ReportDocument.Table t : d.tables()) {
                float[] widths = widths(t, width);
                if (y < MARGIN + 60) {
                    p = p.next();
                    y = p.top;
                }
                if (d.tables().size() > 1) {
                    text(p.cs, bold, 11, t.name(), MARGIN, y - 11, width);
                    y -= 18;
                }
                y = header(p.cs, bold, t, widths, y);
                int printed = 0;
                for (int i = 0; i < t.rows().size(); i++) {
                    if (printed == PDF_MAX_ROWS) {
                        text(p.cs, regular, 8, "... " + (t.rows().size() - printed) + " more rows: download the Excel workbook for all of them.",
                                MARGIN, y - 10, width);
                        y -= ROW;
                        break;
                    }
                    if (y < MARGIN + 20) {
                        p = p.next();
                        y = header(p.cs, bold, t, widths, p.top);
                    }
                    float x = MARGIN;
                    List<Object> row = t.rows().get(i);
                    for (int c = 0; c < widths.length; c++) {
                        String s = ReportDocument.text(row.get(c));
                        float indent = c == 0 ? t.indentOf(i) * 8f : 0;
                        if (t.columns().get(c).numeric()) right(p.cs, regular, 8, s, x, y - 9, widths[c] - 4);
                        else text(p.cs, regular, 8, s, x + indent, y - 9, widths[c] - 4 - indent);
                        x += widths[c];
                    }
                    y -= ROW;
                    printed++;
                }
                if (t.rows().isEmpty()) {
                    text(p.cs, regular, 9, "Nothing to show.", MARGIN, y - 10, width);
                    y -= ROW;
                }
                y -= 14;
            }
            p.close();
            pdf.save(out);
        }
    }

    /** One page being written, with the footer drawn when it is closed. */
    private static final class Page {
        final PDDocument pdf;
        final PDRectangle size;
        final PDType1Font font;
        final String title;
        final PDPageContentStream cs;
        final float top;

        Page(PDDocument pdf, PDRectangle size, PDType1Font font, String title) throws IOException {
            this.pdf = pdf;
            this.size = size;
            this.font = font;
            this.title = title;
            PDPage page = new PDPage(size);
            pdf.addPage(page);
            this.cs = new PDPageContentStream(pdf, page);
            this.top = size.getHeight() - MARGIN;
        }

        Page next() throws IOException {
            close();
            return new Page(pdf, size, font, title);
        }

        void close() throws IOException {
            text(cs, font, 7, title + "  ·  Page " + pdf.getNumberOfPages(), MARGIN, MARGIN - 14, size.getWidth() - 2 * MARGIN);
            cs.close();
        }
    }

    private static float header(PDPageContentStream cs, PDType1Font bold, ReportDocument.Table t, float[] widths, float y) throws IOException {
        float x = MARGIN;
        for (int c = 0; c < widths.length; c++) {
            if (t.columns().get(c).numeric()) right(cs, bold, 8, t.columns().get(c).header(), x, y - 9, widths[c] - 4);
            else text(cs, bold, 8, t.columns().get(c).header(), x, y - 9, widths[c] - 4);
            x += widths[c];
        }
        y -= ROW;
        cs.setLineWidth(0.6f);
        cs.moveTo(MARGIN, y + 2);
        cs.lineTo(x, y + 2);
        cs.stroke();
        return y;
    }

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

    static com.google.zxing.common.BitMatrix qr(String payload) {
        try {
            return new com.google.zxing.qrcode.QRCodeWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                    java.util.Map.of(com.google.zxing.EncodeHintType.MARGIN, 0,
                            com.google.zxing.EncodeHintType.ERROR_CORRECTION, com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M));
        } catch (com.google.zxing.WriterException e) {
            throw new IllegalArgumentException("Cannot make a QR code of this: " + e.getMessage(), e);
        }
    }

    private static void drawMatrix(PDPageContentStream cs, com.google.zxing.common.BitMatrix m, float x, float y, float size)
            throws IOException {
        float cell = size / m.getWidth();
        cs.setNonStrokingColor(0f, 0f, 0f);
        for (int row = 0; row < m.getHeight(); row++) {
            int start = -1;
            for (int col = 0; col <= m.getWidth(); col++) {
                boolean dark = col < m.getWidth() && m.get(col, row);
                if (dark && start < 0) start = col;
                if (!dark && start >= 0) {
                    cs.addRect(x + start * cell, y + size - (row + 1) * cell, (col - start) * cell, cell);
                    start = -1;
                }
            }
        }
        cs.fill();
    }

    static float[] widths(ReportDocument.Table t, float width) {
        float sum = 0;
        for (ReportDocument.Column c : t.columns()) sum += Math.max(1, c.width());
        float[] out = new float[t.columns().size()];
        for (int i = 0; i < out.length; i++) out[i] = Math.max(1, t.columns().get(i).width()) / sum * width;
        return out;
    }

    private static void text(PDPageContentStream cs, PDType1Font font, float size, String text, float x, float baseline, float w)
            throws IOException {
        String fitted = fit(font, size, printable(font, text), w);
        if (fitted.isEmpty()) return;
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, baseline);
        cs.showText(fitted);
        cs.endText();
    }

    private static void right(PDPageContentStream cs, PDType1Font font, float size, String text, float x, float baseline, float w)
            throws IOException {
        String fitted = fit(font, size, printable(font, text), w);
        if (fitted.isEmpty()) return;
        float tw = font.getStringWidth(fitted) / 1000 * size;
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x + w - tw, baseline);
        cs.showText(fitted);
        cs.endText();
    }

    static String fit(PDType1Font font, float size, String text, float width) throws IOException {
        if (text.isEmpty() || font.getStringWidth(text) / 1000 * size <= width) return text;
        String cut = text;
        while (!cut.isEmpty() && font.getStringWidth(cut + "...") / 1000 * size > width) cut = cut.substring(0, cut.length() - 1);
        return cut.isEmpty() ? "" : cut.strip() + "...";
    }

    /** The standard PDF fonts cover Latin-1 only: other characters become '?', control characters go. */
    static String printable(PDType1Font font, String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT) return;
            String s = new String(Character.toChars(cp));
            try {
                font.encode(s);
                out.append(s);
            } catch (IOException | IllegalArgumentException e) {
                out.append('?');
            }
        });
        return out.toString().strip();
    }
}
