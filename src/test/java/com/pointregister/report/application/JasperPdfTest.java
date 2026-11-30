package com.pointregister.report.application;

import com.pointregister.report.application.ReportDocument.Fact;
import com.pointregister.report.application.ReportDocument.TableBuilder;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlWriter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The house PDF design: the committed designs are current, and what they print. */
class JasperPdfTest {

    @Test
    void theCommittedDesignsAreTheOnesTheCodeDescribes() throws Exception {
        for (Map.Entry<String, JasperDesign> e : ReportDesigns.all().entrySet()) {
            String expected = JRXmlWriter.writeReport(e.getValue(), "UTF-8");
            try (InputStream in = JasperPdfTest.class.getResourceAsStream("/reports/" + e.getKey() + ".jrxml")) {
                assertThat(in).as(e.getKey() + ".jrxml is missing: run ReportDesignTool").isNotNull();
                String committed = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                // compared as XML: Jasper's writer does not keep attributes in one order
                assertThat(canonical(committed)).as(e.getKey() + ".jrxml is out of date: run ReportDesignTool")
                        .isEqualTo(canonical(expected));
            }
            assertThat(JasperPdf.design(e.getKey())).as(e.getKey() + ".jasper").isNotNull();
        }
    }

    @Test
    void everyLayoutPrints() throws Exception {
        for (ReportLayouts.Layout l : ReportLayouts.all()) {
            TableBuilder t = new TableBuilder(l.id(), l);
            Object[] cells = new Object[l.columns().size()];
            for (int i = 0; i < cells.length; i++) cells[i] = l.columns().get(i).numeric() && i > 0 ? new BigDecimal("12.5") : "x" + i;
            t.row(cells);
            byte[] pdf = JasperPdf.render(new ReportDocument("Layout " + l.id(), "Org", List.of(), List.of(t.build()), null, null,
                    l.portrait(), List.of()));
            try (PDDocument doc = Loader.loadPDF(pdf)) {
                String text = new PDFTextStripper().getText(doc);
                assertThat(text).as(l.id()).contains(l.columns().getFirst().header()).contains("x0");
                if (l.columns().stream().anyMatch(ReportLayouts.Col::numeric)) assertThat(text).as(l.id()).contains("12.50");
                assertThat(shownPortrait(doc.getPage(0))).as(l.id()).isEqualTo(l.portrait());
            }
        }
    }

    @Test
    void aLongRegisterIsBrandedWatermarkedNumberedAndSaysWhatItLeftOut() throws Exception {
        TableBuilder t = new TableBuilder("Assets", ReportLayouts.REGISTER);
        for (int i = 0; i < JasperPdf.MAX_ROWS + 3; i++) {
            t.row("DESK-" + i, "Desk Ébène " + i, "EDUCATION", "Furniture", "Accra", "Room 4", "Ama", "In use", "Good",
                    LocalDate.of(2026, 1, 15), new BigDecimal("1200.5"), "GHS", "Room 4, Accra ₵");
        }
        byte[] pdf = JasperPdf.render(new ReportDocument("Asset register", "Accra Academy", List.of(new Fact("As at", "2026-10-31")),
                List.of(t.build())));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int pages = doc.getNumberOfPages();
            assertThat(pages).isGreaterThan(50);
            String first = text(doc, 1, 1);
            assertThat(first).contains("Accra Academy").contains("Asset register").contains("As at").contains("2026-10-31")
                    .contains("Code").contains("DESK-0").contains("Ébène").contains("₵").contains("1,200.50")
                    .contains("Page 1 of " + pages);
            String last = text(doc, pages, pages);
            // the header repeats, the running header names the report, and the cut is said
            assertThat(last).contains("Code").contains("Accra Academy  ·  Asset register").contains("3 more rows");
            // every page carries the watermark image
            for (int p : new int[]{0, pages - 1}) assertThat(images(doc.getPage(p))).as("page " + p).isGreaterThanOrEqualTo(1);
            assertThat(doc.getDocumentInformation().getAuthor()).isEqualTo("Accra Academy");
        }
    }

    @Test
    void aGatePassHasItsQrCodeAndSignatureLines() throws Exception {
        TableBuilder t = new TableBuilder("Assets leaving", ReportLayouts.GATE_PASS);
        t.row(1, "GEN-1", "Generator", "Plant", "Good");
        byte[] pdf = JasperPdf.render(new ReportDocument("Gate pass MV-2026-00042", "Org", List.of(new Fact("To", "Kofi Repairs")),
                List.of(t.build()), null, "https://app.pointregister.com/movements/x/gate?o=ORG-1", true, List.of("Released by", "Security")));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(doc)).contains("Gate pass MV-2026-00042").contains("Kofi Repairs")
                    .contains("Released by").contains("Security").contains("Name, signature and date");
            // the watermark and the QR code
            assertThat(images(doc.getPage(0))).isGreaterThanOrEqualTo(2);
        }
    }

    @Test
    void tablesMustMatchTheirLayout() {
        assertThatThrownBy(() -> new TableBuilder("x", ReportLayouts.MOVEMENT_AGE).text("Extra", 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JasperPdf.render(new ReportDocument("x", "Org", List.of(),
                List.of(new TableBuilder("no layout").text("A", 1).build())))).isInstanceOf(IllegalStateException.class);
        // a landscape table on a portrait page is refused, not clipped
        assertThatThrownBy(() -> JasperPdf.render(new ReportDocument("x", "Org", List.of(),
                List.of(new TableBuilder("Assets", ReportLayouts.REGISTER).build()), null, null, true, List.of())))
                .isInstanceOf(IllegalStateException.class);
        assertThat(new TableBuilder("Inventory", ReportLayouts.LINES).header(0, "Branch").build().columns().getFirst().header())
                .isEqualTo("Branch");
    }

    @Test
    void aPhotoThatWillNotDecodeIsLeftOut() {
        // a JPEG header and nothing after it: the header check passes, the decode fails
        byte[] broken = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0};
        assertThat(JasperPdf.decodes(broken)).isFalse();
        byte[] pdf = JasperPdf.render(new ReportDocument("Asset passport: Desk", "Org", List.of(new Fact("Code", "D-1")),
                List.of(new TableBuilder("History", ReportLayouts.PASSPORT_HISTORY).build()), broken, null));
        assertThat(pdf).isNotEmpty();
    }

    @Test
    void theWatermarkIsEmbeddedOncePerPdf() throws Exception {
        TableBuilder t = new TableBuilder("Assets", ReportLayouts.REGISTER);
        for (int i = 0; i < 400; i++) t.row("D-" + i, "Desk", "EDUCATION", "Furniture", "Accra", "", "", "In use", "Good", null, null, "GHS", "Accra");
        byte[] pdf = JasperPdf.render(new ReportDocument("Asset register", "Org", List.of(), List.of(t.build())));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(5);
            var first = doc.getPage(0).getResources();
            var last = doc.getPage(doc.getNumberOfPages() - 1).getResources();
            var a = first.getXObject(first.getXObjectNames().iterator().next()).getCOSObject();
            var b = last.getXObject(last.getXObjectNames().iterator().next()).getCOSObject();
            assertThat(b).isSameAs(a);
        }
    }

    @Test
    void theWatermarkIsKeptPerOrganisationAndOrientation() throws Exception {
        byte[] png = JasperPdf.watermark("Accra Academy", false);
        assertThat(JasperPdf.watermark("Accra Academy", false)).isSameAs(png);
        assertThat(JasperPdf.watermark("Accra Academy", true)).isNotSameAs(png);
        var a = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
        assertThat(a.getWidth()).isGreaterThan(a.getHeight());
        // faint: no pixel is more than a tenth opaque
        int maxAlpha = 0;
        for (int y = 0; y < a.getHeight(); y += 7) for (int x = 0; x < a.getWidth(); x += 7) maxAlpha = Math.max(maxAlpha, a.getRGB(x, y) >>> 24);
        assertThat(maxAlpha).isBetween(1, 26);
    }

    /** The XML with every element's attributes sorted and whitespace between elements dropped. */
    static String canonical(String xml) throws Exception {
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var doc = factory.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        StringBuilder out = new StringBuilder();
        canonical(doc.getDocumentElement(), out);
        return out.toString();
    }

    private static void canonical(org.w3c.dom.Node node, StringBuilder out) {
        if (node.getNodeType() == org.w3c.dom.Node.TEXT_NODE || node.getNodeType() == org.w3c.dom.Node.CDATA_SECTION_NODE) {
            String t = node.getNodeValue().strip();
            if (!t.isEmpty()) out.append(t);
            return;
        }
        if (node.getNodeType() != org.w3c.dom.Node.ELEMENT_NODE) return;
        out.append('<').append(node.getNodeName());
        var attributes = new TreeMap<String, String>();
        var map = node.getAttributes();
        for (int i = 0; i < map.getLength(); i++) attributes.put(map.item(i).getNodeName(), map.item(i).getNodeValue());
        attributes.forEach((k, v) -> out.append(' ').append(k).append("=\"").append(v).append('"'));
        out.append('>');
        var children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) canonical(children.item(i), out);
        out.append("</").append(node.getNodeName()).append('>');
    }

    private static String text(PDDocument doc, int from, int to) throws Exception {
        PDFTextStripper s = new PDFTextStripper();
        s.setStartPage(from);
        s.setEndPage(to);
        return s.getText(doc);
    }

    /** Whether the page shows portrait: a landscape page may be a portrait box turned 90 degrees. */
    private static boolean shownPortrait(PDPage page) {
        boolean box = page.getMediaBox().getWidth() < page.getMediaBox().getHeight();
        return page.getRotation() % 180 == 0 ? box : !box;
    }

    private static int images(PDPage page) throws Exception {
        int n = 0;
        for (var name : page.getResources().getXObjectNames()) {
            if (page.getResources().getXObject(name) instanceof PDImageXObject) n++;
        }
        return n;
    }
}
