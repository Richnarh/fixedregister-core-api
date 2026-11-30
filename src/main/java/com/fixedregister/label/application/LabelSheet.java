package com.fixedregister.label.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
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
import java.util.List;
import java.util.Map;

/**
 * Draws asset labels as a PDF: sheets of A4 labels or one label per page for thermal printers, each with a QR code
 * or a Code 128 barcode, the asset code, the asset's name and a detail line. No database, no Spring.
 */
public final class LabelSheet {
    private static final float MM = 72f / 25.4f;
    /** Quiet zones: white around a QR code and on each side of a barcode, in modules (the symbols' standards). */
    static final int QR_QUIET = 4, CODE128_QUIET = 10;
    /** Narrowest barcode bar a scanner reads reliably, in mm: A4 sheets (laser) and thermal (203 dpi = 0.125 mm dots). */
    static final double MIN_MODULE_A4 = 0.19, MIN_MODULE_THERMAL = 0.25;

    /**
     * The two fonts of one document. PDFBox fonts cache widths and encodings in plain maps, so they are made per
     * document, never shared between requests.
     */
    private record Fonts(PDType1Font regular, PDType1Font bold) {
        static Fonts create() {
            return new Fonts(new PDType1Font(Standard14Fonts.FontName.HELVETICA), new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD));
        }
    }

    /** What goes on one label. {@code payload} is what the QR code holds (a scan URL); the barcode holds the code. */
    public record Label(String code, String name, String detail, String organisation, String payload) {
    }

    /** The label's symbol: a QR code (opens the asset from a phone camera) or a Code 128 barcode (handheld scanners). */
    public enum Symbol { QR, CODE128 }

    /**
     * Sheet and label sizes in millimetres. The A4 ones match common label stock (3 x 8 of 63.5 x 33.9 mm, 2 x 7 of
     * 99.1 x 38.1 mm); the thermal ones put one label on a page of its own size.
     */
    public enum Layout {
        A4_3X8(210, 297, 3, 8, 63.5f, 33.9f, 7.2f, 12.9f, 66.04f, 33.9f),
        A4_2X7(210, 297, 2, 7, 99.1f, 38.1f, 4.7f, 15.1f, 101.6f, 38.1f),
        THERMAL_50X25(50, 25, 1, 1, 50, 25, 0, 0, 50, 25),
        THERMAL_62X29(62, 29, 1, 1, 62, 29, 0, 0, 62, 29);

        final float pageWidth, pageHeight, labelWidth, labelHeight, left, top, pitchX, pitchY;
        final int columns, rows;

        Layout(float pageWidth, float pageHeight, int columns, int rows, float labelWidth, float labelHeight,
               float left, float top, float pitchX, float pitchY) {
            this.pageWidth = pageWidth;
            this.pageHeight = pageHeight;
            this.columns = columns;
            this.rows = rows;
            this.labelWidth = labelWidth;
            this.labelHeight = labelHeight;
            this.left = left;
            this.top = top;
            this.pitchX = pitchX;
            this.pitchY = pitchY;
        }

        public int perPage() {
            return columns * rows;
        }

        public boolean thermal() {
            return perPage() == 1;
        }
    }

    private LabelSheet() {
    }

    /** The PDF. {@code skip} leaves that many positions empty on the first A4 sheet (a part-used sheet). */
    public static byte[] render(List<Label> labels, Layout layout, Symbol symbol, int skip) {
        if (labels.isEmpty()) throw new IllegalArgumentException("no labels");
        int offset = layout.perPage() == 1 ? 0 : Math.floorMod(skip, layout.perPage());
        Fonts fonts = Fonts.create();
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDRectangle size = new PDRectangle(layout.pageWidth * MM, layout.pageHeight * MM);
            PDPage page = null;
            PDPageContentStream cs = null;
            try {
                for (int i = 0; i < labels.size(); i++) {
                    int position = (i + offset) % layout.perPage();
                    if (page == null || position == 0) {
                        if (cs != null) cs.close();
                        page = new PDPage(size);
                        pdf.addPage(page);
                        cs = new PDPageContentStream(pdf, page);
                    }
                    int column = position % layout.columns;
                    int row = position / layout.columns;
                    float x = (layout.left + column * layout.pitchX) * MM;
                    float yTop = size.getHeight() - (layout.top + row * layout.pitchY) * MM;
                    draw(cs, fonts, labels.get(i), symbol, x, yTop - layout.labelHeight * MM, layout.labelWidth * MM, layout.labelHeight * MM);
                }
            } finally {
                if (cs != null) cs.close();
            }
            pdf.getDocumentInformation().setTitle("Asset labels");
            pdf.getDocumentInformation().setCreator("Point Register");
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The label's inner margin, in mm. */
    static float padMm(Layout layout) {
        return Math.min(2f, layout.labelHeight * 0.08f);
    }

    /**
     * The width of one Code 128 module for this code on this layout, in mm, with the quiet zones kept; compare with
     * {@link #minModuleMm}. Long codes on small labels give bars too thin to scan.
     */
    public static double code128ModuleMm(String code, Layout layout) {
        int modules = code128(code).getWidth();
        return (layout.labelWidth - 2 * padMm(layout)) / (modules + 2.0 * CODE128_QUIET);
    }

    public static double minModuleMm(Layout layout) {
        return layout.thermal() ? MIN_MODULE_THERMAL : MIN_MODULE_A4;
    }

    /** One label in the box (x, y) .. (x + w, y + h), in points, y up. */
    private static void draw(PDPageContentStream cs, Fonts fonts, Label label, Symbol symbol, float x, float y, float w, float h)
            throws IOException {
        float pad = Math.min(2 * MM, h * 0.08f);
        if (symbol == Symbol.QR) {
            // the square left of the text holds the code and its quiet zone of 4 modules on every side
            float box = h - 2 * pad;
            BitMatrix matrix = qr(label.payload());
            float module = box / (matrix.getWidth() + 2 * QR_QUIET);
            float side = module * matrix.getWidth();
            drawMatrix(cs, matrix, x + pad + QR_QUIET * module, y + pad + QR_QUIET * module, side, side);
            textBlock(cs, fonts, label, x + pad + box + pad / 2, y + pad, w - box - 2.5f * pad, h - 2 * pad);
        } else {
            float barHeight = (h - 2 * pad) * 0.45f;
            float textHeight = h - 2 * pad - barHeight;
            textBlock(cs, fonts, label, x + pad, y + pad + barHeight + pad / 2, w - 2 * pad, textHeight - pad / 2);
            BitMatrix bars = code128(label.code());
            float module = (w - 2 * pad) / (bars.getWidth() + 2 * CODE128_QUIET);
            drawMatrix(cs, bars, x + pad + CODE128_QUIET * module, y + pad, module * bars.getWidth(), barHeight);
        }
    }

    /** Organisation (small), name (bold), code (bold, larger) and the detail line, top to bottom, each cut to fit. */
    private static void textBlock(PDPageContentStream cs, Fonts fonts, Label label, float x, float y, float w, float h)
            throws IOException {
        // four lines whose heights add up to h: small + name + code + small, with a little space between
        float big = Math.max(4.5f, Math.min(10f, h / 4.4f));
        float small = big * 0.7f;
        float name = big * 0.9f;
        float gap = Math.max(0f, (h - (small + name + big + small)) / 3);
        float baseline = y + h - small * 0.8f;
        line(cs, fonts.regular(), small, label.organisation(), x, baseline, w);
        baseline -= gap + name;
        line(cs, fonts.bold(), name, label.name(), x, baseline, w);
        baseline -= gap + big;
        // the code is what people read out and type: it shrinks to fit before it is ever cut
        float codeSize = shrinkToFit(fonts.bold(), big, Math.min(big, 4f), printable(fonts.bold(), label.code()), w);
        line(cs, fonts.bold(), codeSize, label.code(), x, baseline, w);
        baseline -= gap + small;
        line(cs, fonts.regular(), small, label.detail(), x, baseline, w);
    }

    /** The largest size from {@code size} down to {@code floor} at which {@code text} fits {@code width}. */
    static float shrinkToFit(PDType1Font font, float size, float floor, String text, float width) throws IOException {
        if (text.isEmpty()) return size;
        float natural = font.getStringWidth(text) / 1000;
        return natural * size <= width ? size : Math.max(floor, width / natural);
    }

    /** Writes one line with its baseline at {@code baseline}, cut to fit {@code w}; nothing for blank text. */
    private static void line(PDPageContentStream cs, PDType1Font font, float size, String text, float x, float baseline, float w)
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
                    // the payload is an ASCII URL: no character-set hint, which would add an ECI header
                    Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
        } catch (WriterException e) {
            throw new IllegalArgumentException("Cannot make a QR code of this: " + e.getMessage(), e);
        }
    }

    static BitMatrix code128(String code) {
        return new Code128Writer().encode(code, BarcodeFormat.CODE_128, 0, 0, Map.of(EncodeHintType.MARGIN, 0));
    }

    /** Draws the dark modules of {@code m} scaled into the box; a one-row matrix (a barcode) fills the box's height. */
    private static void drawMatrix(PDPageContentStream cs, BitMatrix m, float x, float y, float w, float h) throws IOException {
        float cellW = w / m.getWidth();
        float cellH = m.getHeight() == 1 ? h : h / m.getHeight();
        cs.setNonStrokingColor(0f, 0f, 0f);
        for (int row = 0; row < m.getHeight(); row++) {
            int start = -1;
            for (int col = 0; col <= m.getWidth(); col++) {
                boolean dark = col < m.getWidth() && m.get(col, row);
                if (dark && start < 0) start = col;
                if (!dark && start >= 0) {
                    float top = m.getHeight() == 1 ? y + h : y + h - row * cellH;
                    cs.addRect(x + start * cellW, top - cellH, (col - start) * cellW, cellH);
                    start = -1;
                }
            }
        }
        cs.fill();
    }
}
