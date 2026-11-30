package com.pointregister.report.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A report as data, before it is written: a title, facts (label and value, e.g. "As at", "Branch"), and one or more
 * tables. {@link ReportWriter} turns it into an Excel workbook (a sheet per table) or a PDF (the tables one after the
 * other). Cells hold plain values: text, numbers, dates; the writer formats them. A PDF may also show a photo (PNG or
 * JPEG bytes) and a QR code at the top right of its first page (an asset's passport).
 */
public record ReportDocument(String title, String organisation, List<Fact> facts, List<Table> tables, byte[] photo,
                             String qrPayload, boolean portrait, List<String> signatures) {

    /** A landscape report without a photo, QR code or signatures. */
    public ReportDocument(String title, String organisation, List<Fact> facts, List<Table> tables) {
        this(title, organisation, facts, tables, null, null, false, List.of());
    }

    /** A portrait document with a photo and a QR code (the asset passport). */
    public ReportDocument(String title, String organisation, List<Fact> facts, List<Table> tables, byte[] photo, String qrPayload) {
        this(title, organisation, facts, tables, photo, qrPayload, true, List.of());
    }

    public record Fact(String label, String value) {
    }

    /** A column: its header, its relative width in the PDF, and whether numbers align right. */
    public record Column(String header, float width, boolean numeric) {
        public static Column text(String header, float width) {
            return new Column(header, width, false);
        }

        public static Column number(String header, float width) {
            return new Column(header, width, true);
        }
    }

    /**
     * A table; {@code indent} per row (tree levels) indents its first cell, empty for none. {@code layout} is the
     * design it prints with in a PDF ({@link ReportLayouts}); null for a table only ever written to Excel.
     */
    public record Table(String name, List<Column> columns, List<List<Object>> rows, List<Integer> indent,
                        ReportLayouts.Layout layout) {
        public Table {
            Objects.requireNonNull(name);
            columns = List.copyOf(columns);
            rows = List.copyOf(rows);
            indent = indent == null ? List.of() : List.copyOf(indent);
            for (List<Object> row : rows) {
                if (row.size() != columns.size()) {
                    throw new IllegalArgumentException("Row of " + row.size() + " cells in a table of " + columns.size() + " columns");
                }
            }
        }

        public int indentOf(int row) {
            return row < indent.size() ? indent.get(row) : 0;
        }
    }

    public ReportDocument {
        facts = List.copyOf(facts);
        tables = List.copyOf(tables);
        signatures = signatures == null ? List.of() : List.copyOf(signatures);
    }

    /** Builds a table row by row. */
    public static final class TableBuilder {
        private final String name;
        private final List<Column> columns = new ArrayList<>();
        private final List<List<Object>> rows = new ArrayList<>();
        private final List<Integer> indent = new ArrayList<>();
        private final ReportLayouts.Layout layout;

        public TableBuilder(String name) {
            this.name = name;
            this.layout = null;
        }

        /** A table with the layout's columns and headers (rename a header with {@link #header}). */
        public TableBuilder(String name, ReportLayouts.Layout layout) {
            this.name = name;
            this.layout = layout;
            for (ReportLayouts.Col c : layout.columns()) columns.add(new Column(c.header(), c.width(), c.numeric()));
        }

        /** Renames column {@code index} (e.g. the first column of an inventory table: Branch, Location, Custodian). */
        public TableBuilder header(int index, String header) {
            Column c = columns.get(index);
            columns.set(index, new Column(header, c.width(), c.numeric()));
            return this;
        }

        public TableBuilder text(String header, float width) {
            if (layout != null) throw new IllegalStateException("A table with a layout takes its columns from it");
            columns.add(Column.text(header, width));
            return this;
        }

        public TableBuilder number(String header, float width) {
            if (layout != null) throw new IllegalStateException("A table with a layout takes its columns from it");
            columns.add(Column.number(header, width));
            return this;
        }

        public TableBuilder row(Object... cells) {
            return rowAt(0, cells);
        }

        public TableBuilder rowAt(int level, Object... cells) {
            List<Object> r = new ArrayList<>(cells.length);
            for (Object c : cells) r.add(c);
            rows.add(r);
            indent.add(level);
            return this;
        }

        public int size() {
            return rows.size();
        }

        public Table build() {
            return new Table(name, columns, rows, indent, layout);
        }
    }

    /** How a cell reads as text (the PDF, and the Excel cells that are not numbers or dates). */
    public static String text(Object v) {
        if (v == null) return "";
        if (v instanceof BigDecimal b) return String.format("%,.2f", b);
        if (v instanceof Double d) return String.format("%,.2f", d);
        if (v instanceof Long || v instanceof Integer) return String.format("%,d", ((Number) v).longValue());
        if (v instanceof LocalDate d) return d.toString();
        if (v instanceof OffsetDateTime t) return t.toLocalDate() + " " + String.format("%02d:%02d", t.getHour(), t.getMinute());
        if (v instanceof Boolean b) return b ? "Yes" : "No";
        return v.toString();
    }
}
