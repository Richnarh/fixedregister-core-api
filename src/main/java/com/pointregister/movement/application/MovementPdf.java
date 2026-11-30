package com.pointregister.movement.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Draws a movement's printable documents on A4: a header, the facts as label and value pairs, the assets as a table
 * (continued on further pages), and either a QR code (the gate pass) or signature lines (the transfer note). Pure:
 * everything it prints is passed in.
 */
final class MovementPdf {
    private static final float MM = 72f / 25.4f;
    private static final float MARGIN = 15 * MM;
    private static final float ROW = 14f;

    /** One printed document. {@code qrPayload} null: no QR code; {@code signatures} empty: no signature block. */
    record Document(String title, String organisation, String number, List<String[]> facts, String[] columns,
                    float[] widths, List<String[]> rows, String qrPayload, List<String> signatures, String footer) {
    }

    private MovementPdf() {
    }

    static byte[] render(Document d) {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            pdf.getDocumentInformation().setCreator("Point Register");
            pdf.getDocumentInformation().setTitle(d.title() + " " + d.number());
            PDRectangle size = PDRectangle.A4;
            float width = size.getWidth() - 2 * MARGIN;

            PDPage page = new PDPage(size);
            pdf.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(pdf, page);
            float y = size.getHeight() - MARGIN;

            // header: organisation, title and number; the QR code on the right
            float qrSize = 32 * MM;
            if (d.qrPayload() != null) {
                drawMatrix(cs, qr(d.qrPayload()), size.getWidth() - MARGIN - qrSize, y - qrSize, qrSize, qrSize);
            }
            float textWidth = d.qrPayload() != null ? width - qrSize - 6 * MM : width;
            text(cs, regular, 10, d.organisation(), MARGIN, y - 10, textWidth);
            text(cs, bold, 18, d.title(), MARGIN, y - 30, textWidth);
            text(cs, bold, 13, d.number(), MARGIN, y - 48, textWidth);
            y -= 60;

            // the facts, two columns of label: value
            float col = (textWidth) / 2;
            for (int i = 0; i < d.facts().size(); i += 2) {
                for (int j = 0; j < 2 && i + j < d.facts().size(); j++) {
                    String[] f = d.facts().get(i + j);
                    float x = MARGIN + j * col;
                    text(cs, bold, 8, f[0], x, y, col - 4);
                    text(cs, regular, 10, f[1], x, y - 11, col - 4);
                }
                y -= 26;
            }
            if (d.qrPayload() != null) y = Math.min(y, size.getHeight() - MARGIN - qrSize - 8);
            y -= 6;

            // the assets
            float[] widths = scaled(d.widths(), width);
            y = header(cs, bold, d.columns(), widths, y);
            int index = 0;
            for (String[] row : d.rows()) {
                if (y < MARGIN + 30 + (index == d.rows().size() - 1 && !d.signatures().isEmpty() ? 70 : 0)) {
                    footer(cs, regular, d.footer(), pdf.getNumberOfPages());
                    cs.close();
                    page = new PDPage(size);
                    pdf.addPage(page);
                    cs = new PDPageContentStream(pdf, page);
                    y = size.getHeight() - MARGIN;
                    text(cs, bold, 10, d.title() + " " + d.number() + " (continued)", MARGIN, y - 10, width);
                    y = header(cs, bold, d.columns(), widths, y - 24);
                }
                float x = MARGIN;
                for (int c = 0; c < widths.length; c++) {
                    text(cs, regular, 9, c < row.length ? row[c] : "", x, y - 10, widths[c] - 4);
                    x += widths[c];
                }
                y -= ROW;
                rule(cs, MARGIN, y + 2, width, 0.3f);
                index++;
            }
            text(cs, regular, 9, d.rows().size() + (d.rows().size() == 1 ? " asset" : " assets"), MARGIN, y - 12, width);
            y -= 30;

            // signatures
            if (!d.signatures().isEmpty()) {
                if (y < MARGIN + 60) {
                    footer(cs, regular, d.footer(), pdf.getNumberOfPages());
                    cs.close();
                    page = new PDPage(size);
                    pdf.addPage(page);
                    cs = new PDPageContentStream(pdf, page);
                    y = size.getHeight() - MARGIN - 20;
                }
                float sw = width / d.signatures().size();
                for (int s = 0; s < d.signatures().size(); s++) {
                    float x = MARGIN + s * sw;
                    rule(cs, x, y - 30, sw - 10 * MM, 0.6f);
                    text(cs, regular, 8, d.signatures().get(s), x, y - 40, sw - 10 * MM);
                    text(cs, regular, 8, "Name, signature and date", x, y - 50, sw - 10 * MM);
                }
            }
            footer(cs, regular, d.footer(), pdf.getNumberOfPages());
            cs.close();
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static float header(PDPageContentStream cs, PDType1Font bold, String[] columns, float[] widths, float y) throws IOException {
        float x = MARGIN;
        for (int c = 0; c < columns.length; c++) {
            text(cs, bold, 8, columns[c], x, y - 10, widths[c] - 4);
            x += widths[c];
        }
        y -= ROW;
        float total = 0;
        for (float w : widths) total += w;
        rule(cs, MARGIN, y + 2, total, 0.8f);
        return y;
    }

    private static void footer(PDPageContentStream cs, PDType1Font font, String footer, int page) throws IOException {
        text(cs, font, 7, footer + "  ·  Page " + page, MARGIN, MARGIN - 12, PDRectangle.A4.getWidth() - 2 * MARGIN);
    }

    private static float[] scaled(float[] weights, float width) {
        float sum = 0;
        for (float w : weights) sum += w;
        float[] out = new float[weights.length];
        for (int i = 0; i < weights.length; i++) out[i] = weights[i] / sum * width;
        return out;
    }

    private static void rule(PDPageContentStream cs, float x, float y, float w, float thickness) throws IOException {
        cs.setLineWidth(thickness);
        cs.moveTo(x, y);
        cs.lineTo(x + w, y);
        cs.stroke();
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

    /** The text cut, with "...", to fit {@code width} at {@code size}. */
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

    static BitMatrix qr(String payload) {
        try {
            return new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
        } catch (WriterException e) {
            throw new IllegalArgumentException("Cannot make a QR code of this: " + e.getMessage(), e);
        }
    }

    private static void drawMatrix(PDPageContentStream cs, BitMatrix m, float x, float y, float w, float h) throws IOException {
        float cell = w / m.getWidth();
        cs.setNonStrokingColor(0f, 0f, 0f);
        for (int row = 0; row < m.getHeight(); row++) {
            int start = -1;
            for (int col = 0; col <= m.getWidth(); col++) {
                boolean dark = col < m.getWidth() && m.get(col, row);
                if (dark && start < 0) start = col;
                if (!dark && start >= 0) {
                    cs.addRect(x + start * cell, y + h - (row + 1) * cell, (col - start) * cell, cell);
                    start = -1;
                }
            }
        }
        cs.fill();
    }

    /** Rows for tests and callers that build them up. */
    static List<String[]> rows() {
        return new ArrayList<>();
    }
}
