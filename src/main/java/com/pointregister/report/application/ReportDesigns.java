package com.pointregister.report.application;

import net.sf.jasperreports.engine.JRDataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.design.*;
import net.sf.jasperreports.engine.type.*;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The house style of the PDF reports, as JasperReports designs. A page frame (landscape for reports, portrait for the
 * passport and movement documents) carries the brand band, the organisation, the title, the facts, an optional photo
 * and QR code, the organisation's name as a watermark, the page footer and signature lines; each table is a section
 * design ({@link ReportLayouts}) the frame prints one after the other. Used only by {@code ReportDesignTool}, which
 * writes each design as a {@code .jrxml} (to open in Jaspersoft Studio) and compiles it to the {@code .jasper} the
 * app loads: the app never compiles a design itself.
 */
public final class ReportDesigns {
    public static final String FONT = "DejaVu Sans";
    public static final Color NAVY = new Color(0x1F, 0x3A, 0x5F);
    public static final Color TEAL = new Color(0x1E, 0x7A, 0x6E);
    public static final Color INK = new Color(0x22, 0x2B, 0x36);
    public static final Color GREY = new Color(0x5F, 0x6B, 0x7A);
    public static final Color ZEBRA = new Color(0xF3, 0xF6, 0xF9);
    public static final Color RULE = new Color(0xD9, 0xE0, 0xE8);

    static final int MARGIN = 28;
    static final int LANDSCAPE_WIDTH = 842 - 2 * MARGIN;
    static final int PORTRAIT_WIDTH = 595 - 2 * MARGIN;
    /** Room kept at the top right of the first page for a photo and a QR code. */
    static final int IMAGES_WIDTH = 160;
    /** The most signature lines a document has. */
    public static final int SIGNATURES = 3;

    public static String frameName(boolean portrait) {
        return portrait ? "report_portrait" : "report_landscape";
    }

    public static String factsName(boolean portrait) {
        return portrait ? "facts_portrait" : "facts_landscape";
    }

    private ReportDesigns() {
    }

    /** Builds element UUIDs from the design's name and a counter, so a rebuilt design is byte-for-byte the same. */
    private static final class Ids {
        private final String design;
        private int next;

        Ids(String design) {
            this.design = design;
        }

        UUID next() {
            return UUID.nameUUIDFromBytes((design + ":" + next++).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Every design, by file name: the two page frames, the two fact blocks and a section per layout. */
    public static java.util.Map<String, JasperDesign> all() throws JRException {
        java.util.Map<String, JasperDesign> out = new java.util.LinkedHashMap<>();
        for (boolean portrait : new boolean[]{false, true}) {
            out.put(frameName(portrait), frame(portrait));
            out.put(factsName(portrait), facts(portrait));
        }
        for (ReportLayouts.Layout l : ReportLayouts.all()) out.put(l.design(), section(l));
        return out;
    }

    // ---- a table

    /** A table: headers from parameters H0.., cells c0.. (text), striped rows, numbers right, a note under it. */
    public static JasperDesign section(ReportLayouts.Layout layout) throws JRException {
        int width = layout.portrait() ? PORTRAIT_WIDTH : LANDSCAPE_WIDTH;
        JasperDesign d = base(layout.design(), width, width, 0);
        Ids ids = new Ids(layout.design());
        d.setUUID(ids.next());
        d.setWhenNoDataType(WhenNoDataTypeEnum.NO_DATA_SECTION);

        JRDesignStyle zebra = new JRDesignStyle();
        zebra.setName("row");
        zebra.setMode(ModeEnum.TRANSPARENT);
        JRDesignConditionalStyle even = new JRDesignConditionalStyle();
        even.setConditionExpression(new JRDesignExpression("$V{REPORT_COUNT} % 2 == 0"));
        even.setMode(ModeEnum.OPAQUE);
        even.setBackcolor(ZEBRA);
        zebra.addConditionalStyle(even);
        d.addStyle(zebra);

        int[] widths = widths(layout, width);
        JRDesignBand header = new JRDesignBand();
        header.setHeight(18);
        JRDesignBand detail = new JRDesignBand();
        detail.setHeight(15);
        int x = 0;
        for (int i = 0; i < layout.columns().size(); i++) {
            ReportLayouts.Col c = layout.columns().get(i);
            parameter(d, "H" + i, String.class);
            field(d, "c" + i, String.class);
            JRDesignTextField h = text(ids, "$P{H" + i + "}", x, 0, widths[i], 18, 7f, true, Color.WHITE);
            h.setMode(ModeEnum.OPAQUE);
            h.setBackcolor(NAVY);
            pad(h, c.numeric());
            header.addElement(h);
            JRDesignTextField cell = text(ids, "$F{c" + i + "}", x, 0, widths[i], 15, 7.5f, false, INK);
            cell.setStyle(zebra);
            cell.setTextAdjust(TextAdjustEnum.STRETCH_HEIGHT);
            cell.setStretchType(StretchTypeEnum.CONTAINER_HEIGHT);
            cell.getLineBox().getBottomPen().setLineWidth(0.25f);
            cell.getLineBox().getBottomPen().setLineColor(RULE);
            pad(cell, c.numeric());
            detail.addElement(cell);
            x += widths[i];
        }
        d.setColumnHeader(header);
        ((JRDesignSection) d.getDetailSection()).addBand(detail);

        parameter(d, "NOTE", String.class);
        JRDesignBand summary = new JRDesignBand();
        summary.setHeight(16);
        JRDesignTextField note = text(ids, "$P{NOTE}", 0, 3, width, 13, 7f, false, GREY);
        note.setItalic(true);
        note.setPrintWhenExpression(new JRDesignExpression("$P{NOTE} != null"));
        summary.addElement(note);
        d.setSummary(summary);

        JRDesignBand none = new JRDesignBand();
        none.setHeight(18);
        JRDesignStaticText empty = new JRDesignStaticText();
        place(empty, ids, 0, 2, width, 14);
        empty.setText("Nothing to show.");
        font(empty, 8f, false, GREY);
        empty.setItalic(true);
        none.addElement(empty);
        d.setNoData(none);
        return d;
    }

    /** Each column's width in points: the layout's relative widths spread over the page, the last taking the rest. */
    static int[] widths(ReportLayouts.Layout layout, int width) {
        float sum = 0;
        for (ReportLayouts.Col c : layout.columns()) sum += Math.max(1, c.width());
        int[] out = new int[layout.columns().size()];
        int used = 0;
        for (int i = 0; i < out.length; i++) {
            out[i] = i == out.length - 1 ? width - used : Math.round(Math.max(1, layout.columns().get(i).width()) / sum * width);
            used += out[i];
        }
        return out;
    }

    // ---- the facts under the title

    public static JasperDesign facts(boolean portrait) throws JRException {
        String name = factsName(portrait);
        int width = (portrait ? PORTRAIT_WIDTH : LANDSCAPE_WIDTH) - IMAGES_WIDTH;
        JasperDesign d = base(name, width, width, 0);
        Ids ids = new Ids(name);
        d.setUUID(ids.next());
        field(d, "label", String.class);
        field(d, "value", String.class);
        JRDesignBand row = new JRDesignBand();
        row.setHeight(13);
        JRDesignTextField label = text(ids, "$F{label}", 0, 0, 100, 13, 7f, true, GREY);
        label.setTextAdjust(TextAdjustEnum.STRETCH_HEIGHT);
        row.addElement(label);
        JRDesignTextField value = text(ids, "$F{value}", 104, 0, width - 104, 13, 8.5f, false, INK);
        value.setTextAdjust(TextAdjustEnum.STRETCH_HEIGHT);
        row.addElement(value);
        ((JRDesignSection) d.getDetailSection()).addBand(row);
        return d;
    }

    // ---- the page frame

    public static JasperDesign frame(boolean portrait) throws JRException {
        String name = frameName(portrait);
        int pageWidth = portrait ? 595 : 842, pageHeight = portrait ? 842 : 595;
        int width = pageWidth - 2 * MARGIN;
        JasperDesign d = base(name, pageWidth, width, MARGIN);
        d.setPageHeight(pageHeight);
        if (!portrait) d.setOrientation(OrientationEnum.LANDSCAPE);
        Ids ids = new Ids(name);
        d.setUUID(ids.next());
        for (String p : new String[]{"ORG", "TITLE", "MADE"}) parameter(d, p, String.class);
        // the pictures arrive as their bytes (PNG or JPEG, kept as they are); declared Object, which Jasper draws from bytes
        for (String p : new String[]{"WATERMARK", "PHOTO", "QR"}) parameter(d, p, Object.class);
        parameter(d, "FACTS", JRDataSource.class);
        parameter(d, "FACTS_REPORT", JasperReport.class);
        for (int i = 1; i <= SIGNATURES; i++) parameter(d, "SIG" + i, String.class);
        field(d, "title", String.class);
        field(d, "report", JasperReport.class);
        field(d, "rows", JRDataSource.class);
        field(d, "params", java.util.Map.class);

        // the organisation's name across every page, behind everything
        JRDesignBand background = new JRDesignBand();
        background.setHeight(pageHeight - 2 * MARGIN);
        JRDesignImage watermark = image(ids, "$P{WATERMARK}", 0, 0, width, pageHeight - 2 * MARGIN);
        background.addElement(watermark);
        d.setBackground(background);

        // first page: brand band, organisation, title, when it was made, facts; photo and QR code at the right
        JRDesignBand title = new JRDesignBand();
        title.setHeight(104);
        JRDesignRectangle band = new JRDesignRectangle();
        place(band, ids, 0, 0, width, 5);
        band.setMode(ModeEnum.OPAQUE);
        band.setBackcolor(NAVY);
        band.getLinePen().setLineWidth(0f);
        title.addElement(band);
        JRDesignRectangle accent = new JRDesignRectangle();
        place(accent, ids, 0, 5, 90, 2);
        accent.setMode(ModeEnum.OPAQUE);
        accent.setBackcolor(TEAL);
        accent.getLinePen().setLineWidth(0f);
        title.addElement(accent);
        int textWidth = width - IMAGES_WIDTH;
        title.addElement(text(ids, "$P{ORG}", 0, 14, textWidth, 14, 10f, true, GREY));
        JRDesignTextField heading = text(ids, "$P{TITLE}", 0, 29, textWidth, 26, 18f, true, NAVY);
        heading.setTextAdjust(TextAdjustEnum.STRETCH_HEIGHT);
        title.addElement(heading);
        JRDesignTextField made = text(ids, "\"Made \" + $P{MADE}", 0, 56, textWidth, 12, 7.5f, false, GREY);
        made.setPositionType(PositionTypeEnum.FLOAT);
        title.addElement(made);
        JRDesignImage qr = image(ids, "$P{QR}", width - 72, 12, 72, 72);
        qr.setPrintWhenExpression(new JRDesignExpression("$P{QR} != null"));
        title.addElement(qr);
        JRDesignImage photo = image(ids, "$P{PHOTO}", width - IMAGES_WIDTH + 4, 12, 80, 80);
        photo.setPrintWhenExpression(new JRDesignExpression("$P{PHOTO} != null"));
        title.addElement(photo);
        JRDesignSubreport facts = new JRDesignSubreport(d);
        place(facts, ids, 0, 74, textWidth, 20);
        facts.setPositionType(PositionTypeEnum.FLOAT);
        facts.setDataSourceExpression(new JRDesignExpression("$P{FACTS}"));
        facts.setExpression(new JRDesignExpression("$P{FACTS_REPORT}"));
        title.addElement(facts);
        d.setTitle(title);

        // later pages: a slim reminder of whose report it is
        JRDesignBand header = new JRDesignBand();
        header.setHeight(20);
        header.setPrintWhenExpression(new JRDesignExpression("$V{PAGE_NUMBER} > 1"));
        JRDesignTextField running = text(ids, "$P{ORG} + \"  ·  \" + $P{TITLE}", 0, 0, width, 13, 7.5f, true, GREY);
        header.addElement(running);
        JRDesignLine under = new JRDesignLine();
        place(under, ids, 0, 15, width, 1);
        under.getLinePen().setLineWidth(0.75f);
        under.getLinePen().setLineColor(NAVY);
        header.addElement(under);
        d.setPageHeader(header);

        // each table, with its heading
        JRDesignBand detail = new JRDesignBand();
        detail.setHeight(38);
        detail.setSplitType(SplitTypeEnum.STRETCH);
        JRDesignTextField heading2 = text(ids, "$F{title}", 0, 4, width, 16, 10.5f, true, NAVY);
        heading2.setPrintWhenExpression(new JRDesignExpression("$F{title} != null && !$F{title}.isEmpty()"));
        heading2.setRemoveLineWhenBlank(true);
        detail.addElement(heading2);
        JRDesignSubreport table = new JRDesignSubreport(d);
        place(table, ids, 0, 22, width, 12);
        table.setPositionType(PositionTypeEnum.FLOAT);
        table.setParametersMapExpression(new JRDesignExpression("$F{params}"));
        table.setDataSourceExpression(new JRDesignExpression("$F{rows}"));
        table.setExpression(new JRDesignExpression("$F{report}"));
        detail.addElement(table);
        ((JRDesignSection) d.getDetailSection()).addBand(detail);

        // signature lines, when the document has them
        JRDesignBand summary = new JRDesignBand();
        summary.setHeight(70);
        summary.setPrintWhenExpression(new JRDesignExpression("$P{SIG1} != null"));
        int box = (width - 2 * 24) / SIGNATURES;
        for (int i = 0; i < SIGNATURES; i++) {
            int bx = i * (box + 24);
            String sig = "$P{SIG" + (i + 1) + "}";
            JRDesignLine line = new JRDesignLine();
            place(line, ids, bx, 40, box, 1);
            line.getLinePen().setLineWidth(0.75f);
            line.getLinePen().setLineColor(INK);
            line.setPrintWhenExpression(new JRDesignExpression(sig + " != null"));
            summary.addElement(line);
            JRDesignTextField who = text(ids, sig, bx, 44, box, 11, 8f, true, INK);
            who.setPrintWhenExpression(new JRDesignExpression(sig + " != null"));
            summary.addElement(who);
            JRDesignStaticText hint = new JRDesignStaticText();
            place(hint, ids, bx, 55, box, 10);
            hint.setText("Name, signature and date");
            font(hint, 7f, false, GREY);
            hint.setPrintWhenExpression(new JRDesignExpression(sig + " != null"));
            summary.addElement(hint);
        }
        d.setSummary(summary);

        // footer: brand, organisation and when it was made; page x of y
        JRDesignBand footer = new JRDesignBand();
        footer.setHeight(22);
        JRDesignLine rule = new JRDesignLine();
        place(rule, ids, 0, 4, width, 1);
        rule.getLinePen().setLineWidth(0.5f);
        rule.getLinePen().setLineColor(RULE);
        footer.addElement(rule);
        footer.addElement(text(ids, "\"Point Register  ·  \" + $P{ORG} + \"  ·  made \" + $P{MADE}", 0, 8, width - 120, 12, 7f, false, GREY));
        JRDesignTextField page = text(ids, "\"Page \" + $V{PAGE_NUMBER} + \" of\"", width - 120, 8, 92, 12, 7f, false, GREY);
        page.setHorizontalTextAlign(HorizontalTextAlignEnum.RIGHT);
        footer.addElement(page);
        JRDesignTextField pages = text(ids, "\" \" + $V{PAGE_NUMBER}", width - 28, 8, 28, 12, 7f, false, GREY);
        pages.setEvaluationTime(EvaluationTimeEnum.REPORT);
        footer.addElement(pages);
        d.setPageFooter(footer);
        return d;
    }

    // ---- helpers

    private static JasperDesign base(String name, int pageWidth, int columnWidth, int margin) {
        JasperDesign d = new JasperDesign();
        d.setName(name);
        d.setLanguage("java");
        d.setPageWidth(pageWidth);
        d.setPageHeight(842);
        d.setColumnWidth(columnWidth);
        d.setLeftMargin(margin);
        d.setRightMargin(margin);
        d.setTopMargin(margin);
        d.setBottomMargin(margin);
        return d;
    }

    private static void parameter(JasperDesign d, String name, Class<?> type) throws JRException {
        JRDesignParameter p = new JRDesignParameter();
        p.setName(name);
        p.setValueClass(type);
        d.addParameter(p);
    }

    private static void field(JasperDesign d, String name, Class<?> type) throws JRException {
        JRDesignField f = new JRDesignField();
        f.setName(name);
        f.setValueClass(type);
        d.addField(f);
    }

    private static void place(JRDesignElement e, Ids ids, int x, int y, int w, int h) {
        e.setUUID(ids.next());
        e.setX(x);
        e.setY(y);
        e.setWidth(w);
        e.setHeight(h);
    }

    private static void font(JRDesignTextElement t, float size, boolean bold, Color color) {
        t.setFontName(FONT);
        t.setFontSize(size);
        t.setBold(bold);
        t.setForecolor(color);
        t.setVerticalTextAlign(VerticalTextAlignEnum.MIDDLE);
    }

    private static JRDesignTextField text(Ids ids, String expression, int x, int y, int w, int h, float size, boolean bold, Color color) {
        JRDesignTextField t = new JRDesignTextField();
        place(t, ids, x, y, w, h);
        font(t, size, bold, color);
        t.setBlankWhenNull(true);
        t.setExpression(new JRDesignExpression(expression));
        return t;
    }

    private static void pad(JRDesignTextField t, boolean numeric) {
        t.getLineBox().setLeftPadding(3);
        t.getLineBox().setRightPadding(3);
        t.setHorizontalTextAlign(numeric ? HorizontalTextAlignEnum.RIGHT : HorizontalTextAlignEnum.LEFT);
    }

    private static JRDesignImage image(Ids ids, String expression, int x, int y, int w, int h) {
        JRDesignImage i = new JRDesignImage(null);
        place(i, ids, x, y, w, h);
        i.setScaleImage(ScaleImageEnum.RETAIN_SHAPE);
        i.setHorizontalImageAlign(HorizontalImageAlignEnum.CENTER);
        i.setVerticalImageAlign(VerticalImageAlignEnum.MIDDLE);
        i.setOnErrorType(OnErrorTypeEnum.BLANK);
        // the same picture on every page (the watermark) is embedded once
        i.setUsingCache(true);
        i.setExpression(new JRDesignExpression(expression));
        return i;
    }
}
