package com.pointregister.report.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.pointregister.utils.AppTime;
import net.sf.jasperreports.engine.*;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.util.JRLoader;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.pdf.JRPdfExporter;
import net.sf.jasperreports.pdf.SimplePdfExporterConfiguration;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prints a {@link ReportDocument} as a PDF with the house JasperReports designs ({@link ReportDesigns}): the page frame,
 * the facts, and one section design per table ({@link ReportLayouts}), compiled ahead of time to
 * {@code /reports/*.jasper} (the app never compiles a design). Every page carries the organisation's name as a
 * watermark. A table prints at most {@value #MAX_ROWS} rows and says how many it left out; the Excel workbook has
 * them all.
 */
public final class JasperPdf {
    public static final int MAX_ROWS = 5000;
    private static final DateTimeFormatter MADE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH);
    private static final Map<String, JasperReport> DESIGNS = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> WATERMARKS = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > 64;
        }
    });
    /** At most this many PDFs are printed at once: a large register takes a good share of the heap while it fills. */
    private static final java.util.concurrent.Semaphore PRINTING = new java.util.concurrent.Semaphore(2);
    /** Pages kept in memory per fill before the rest are compressed. */
    private static final int PAGES_IN_MEMORY = 50;

    private JasperPdf() {
    }

    public static byte[] render(ReportDocument d) {
        PRINTING.acquireUninterruptibly();
        net.sf.jasperreports.engine.fill.JRGzipVirtualizer virtualizer = new net.sf.jasperreports.engine.fill.JRGzipVirtualizer(PAGES_IN_MEMORY);
        try {
            Map<String, Object> p = new HashMap<>();
            String org = Objects.requireNonNullElse(d.organisation(), "");
            p.put("ORG", org);
            p.put("TITLE", d.title());
            p.put("MADE", MADE.format(AppTime.now().withOffsetSameInstant(ZoneOffset.UTC)));
            p.put("WATERMARK", watermark(org, d.portrait()));
            p.put(JRParameter.REPORT_VIRTUALIZER, virtualizer);
            // the photo as it was uploaded, when it can be drawn (a file that will not decode is left out)
            if (d.photo() != null && ReportWriter.drawable(d.photo()) && decodes(d.photo())) p.put("PHOTO", d.photo());
            if (d.qrPayload() != null) p.put("QR", png(qr(d.qrPayload())));
            List<Map<String, ?>> facts = new ArrayList<>();
            for (ReportDocument.Fact f : d.facts()) facts.add(Map.of("label", f.label(), "value", Objects.requireNonNullElse(f.value(), "")));
            p.put("FACTS", new JRMapCollectionDataSource(facts));
            p.put("FACTS_REPORT", design(ReportDesigns.factsName(d.portrait())));
            for (int i = 0; i < ReportDesigns.SIGNATURES; i++) {
                if (i < d.signatures().size()) p.put("SIG" + (i + 1), d.signatures().get(i));
            }
            List<Map<String, ?>> sections = new ArrayList<>();
            for (ReportDocument.Table t : d.tables()) {
                if (t.layout() != null && t.layout().portrait() != d.portrait()) {
                    throw new IllegalStateException("Table " + t.name() + " is laid out for the other orientation");
                }
                sections.add(section(t, d.tables().size() > 1, virtualizer));
            }
            JasperPrint print = JasperFillManager.fillReport(design(ReportDesigns.frameName(d.portrait())), p,
                    new JRMapCollectionDataSource(sections));
            JRPdfExporter exporter = new JRPdfExporter();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            exporter.setExporterInput(new SimpleExporterInput(print));
            exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(out));
            SimplePdfExporterConfiguration config = new SimplePdfExporterConfiguration();
            config.setMetadataTitle(d.title());
            config.setMetadataAuthor(org);
            config.setMetadataCreator("Point Register");
            exporter.setConfiguration(config);
            exporter.exportReport();
            return out.toByteArray();
        } catch (JRException e) {
            throw new IllegalStateException("The report could not be printed: " + e.getMessage(), e);
        } finally {
            virtualizer.cleanup();
            PRINTING.release();
        }
    }

    /** Whether the image's pixels can be read (a header that looks right can still hide a file that will not decode). */
    static boolean decodes(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes)) != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One table for the frame: its heading, its design, its rows as text, its headers and a note when cut short. */
    private static Map<String, ?> section(ReportDocument.Table t, boolean titled, JRVirtualizer virtualizer) {
        if (t.layout() == null) throw new IllegalStateException("Table " + t.name() + " has no PDF layout");
        if (t.layout().columns().size() != t.columns().size()) {
            throw new IllegalStateException("Table " + t.name() + " does not match its layout " + t.layout().id());
        }
        List<Map<String, ?>> rows = new ArrayList<>();
        int shown = Math.min(t.rows().size(), MAX_ROWS);
        for (int r = 0; r < shown; r++) {
            Map<String, Object> row = new HashMap<>();
            List<Object> cells = t.rows().get(r);
            for (int c = 0; c < cells.size(); c++) {
                String s = ReportDocument.text(cells.get(c));
                if (c == 0 && t.indentOf(r) > 0) s = "   ".repeat(t.indentOf(r)) + s;
                row.put("c" + c, s);
            }
            rows.add(row);
        }
        Map<String, Object> params = new HashMap<>();
        // a subreport does not inherit the virtualizer: it gets the same one
        params.put(JRParameter.REPORT_VIRTUALIZER, virtualizer);
        for (int c = 0; c < t.columns().size(); c++) params.put("H" + c, t.columns().get(c).header());
        if (t.rows().size() > shown) {
            params.put("NOTE", (t.rows().size() - shown) + " more rows are not printed here: download the Excel workbook for all of them.");
        }
        Map<String, Object> section = new HashMap<>();
        section.put("title", titled ? t.name() : null);
        section.put("report", design(t.layout().design()));
        section.put("rows", new JRMapCollectionDataSource(rows));
        section.put("params", params);
        return section;
    }

    /** A compiled design from {@code /reports}, loaded once. */
    static JasperReport design(String name) {
        return DESIGNS.computeIfAbsent(name, n -> {
            try (InputStream in = JasperPdf.class.getResourceAsStream("/reports/" + n + ".jasper")) {
                if (in == null) throw new IllegalStateException("Missing report design /reports/" + n + ".jasper: run ReportDesignTool");
                return (JasperReport) JRLoader.loadObject(in);
            } catch (IOException | JRException e) {
                throw new IllegalStateException("Cannot load report design " + n + ": " + e.getMessage(), e);
            }
        });
    }

    /**
     * The organisation's name, faint and across the page diagonally, drawn at twice the page's size in points; one
     * per organisation and orientation, kept.
     */
    static byte[] watermark(String org, boolean portrait) {
        String key = (portrait ? "P|" : "L|") + org;
        byte[] cached = WATERMARKS.get(key);
        if (cached != null) return cached;
        int w = (portrait ? 595 - 2 * ReportDesigns.MARGIN : 842 - 2 * ReportDesigns.MARGIN) * 2;
        int h = (portrait ? 842 - 2 * ReportDesigns.MARGIN : 595 - 2 * ReportDesigns.MARGIN) * 2;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        String text = org == null || org.isBlank() ? "Point Register" : org.strip();
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double angle = -Math.atan2(h, w);
            double diagonal = Math.hypot(w, h);
            Font font = WATERMARK_FONT.deriveFont(100f);
            double natural = g.getFontMetrics(font).stringWidth(text);
            float size = (float) Math.max(24, Math.min(220, 100 * diagonal * 0.7 / Math.max(1, natural)));
            g.setFont(font.deriveFont(size));
            g.setColor(new Color(ReportDesigns.NAVY.getRed(), ReportDesigns.NAVY.getGreen(), ReportDesigns.NAVY.getBlue(), 20));
            g.translate(w / 2.0, h / 2.0);
            g.rotate(angle);
            int tw = g.getFontMetrics().stringWidth(text);
            g.drawString(text, -tw / 2f, g.getFontMetrics().getAscent() / 3f);
        } finally {
            g.dispose();
        }
        byte[] bytes = png(image);
        WATERMARKS.put(key, bytes);
        return bytes;
    }

    /** The watermark's font: DejaVu Sans Bold from the bundled fonts, so no system font is needed on the server. */
    private static final Font WATERMARK_FONT = loadFont();

    private static Font loadFont() {
        for (String name : new String[]{"DejaVuSans-Bold.ttf", "DejaVuSans.ttf"}) {
            try (InputStream in = JasperPdf.class.getResourceAsStream("/net/sf/jasperreports/fonts/dejavu/" + name)) {
                if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (IOException | FontFormatException e) {
                // the next one, then the logical font
            }
        }
        return new Font(Font.SANS_SERIF, Font.BOLD, 100);
    }

    static BufferedImage qr(String payload) {
        try {
            BitMatrix m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
            int scale = 8;
            BufferedImage image = new BufferedImage(m.getWidth() * scale, m.getHeight() * scale, BufferedImage.TYPE_BYTE_BINARY);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, image.getWidth(), image.getHeight());
                g.setColor(Color.BLACK);
                for (int y = 0; y < m.getHeight(); y++) {
                    for (int x = 0; x < m.getWidth(); x++) if (m.get(x, y)) g.fillRect(x * scale, y * scale, scale, scale);
                }
            } finally {
                g.dispose();
            }
            return image;
        } catch (WriterException e) {
            throw new IllegalStateException("Cannot make a QR code of this: " + e.getMessage(), e);
        }
    }
}
