package com.pointregister.asset.application;

import com.pointregister.catalogue.domain.FieldType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;

/**
 * Turning spreadsheet cells into asset values. A cell arrives as text, a number, true/false or a date (a date-formatted
 * number); empty cells are null. Each method throws {@link IllegalArgumentException} with a message for the report.
 */
public final class ImportRules {
    /** The columns every import sheet has, in order; the category's fields follow as {@code f.<key>}. */
    public static final List<String> COMMON = List.of("category", "name", "code", "tag_code", "branch", "location", "custodian", "status",
            "acquired_condition", "current_condition", "acquisition_date", "acquisition_cost", "currency", "supplier",
            "invoice_number", "description");
    /** Columns a sheet cannot do without. */
    public static final List<String> REQUIRED = List.of("category", "name");
    public static final String FIELD_PREFIX = "f.";
    public static final int MAX_ROWS = 10_000;

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private ImportRules() {
    }

    /** The cell as text: trimmed, a whole number without ".0", a date as yyyy-mm-dd; null when empty. */
    public static String text(Object raw) {
        if (raw == null) return null;
        String s;
        if (raw instanceof Double d) s = whole(d) ? Long.toString(d.longValue()) : BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        else if (raw instanceof LocalDate date) s = date.toString();
        else s = raw.toString();
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    /** A number from a number cell or text such as "1,250.50" or "450". */
    public static BigDecimal number(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Double d) return BigDecimal.valueOf(d);
        String s = text(raw);
        if (s == null) return null;
        try {
            return new BigDecimal(s.replace(",", "").replace(" ", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("is not a number");
        }
    }

    /** A date from a date cell, yyyy-mm-dd or dd/mm/yyyy. */
    public static LocalDate date(Object raw) {
        if (raw == null) return null;
        if (raw instanceof LocalDate d) return d;
        String s = text(raw);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(s, DMY);
            } catch (DateTimeParseException e2) {
                throw new IllegalArgumentException("is not a date (yyyy-mm-dd or dd/mm/yyyy)");
            }
        }
    }

    /** Yes or no: true/false cells, yes/no, true/false, y/n, 1/0 in any case. */
    public static Boolean bool(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Boolean b) return b;
        String s = text(raw);
        if (s == null) return null;
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "yes", "y", "true", "1" -> true;
            case "no", "n", "false", "0" -> false;
            default -> throw new IllegalArgumentException("is not yes or no");
        };
    }

    /** An enum value from text such as "in use", "Under repair" or "IN_USE". */
    public static <E extends Enum<E>> E choice(Class<E> type, Object raw) {
        String s = text(raw);
        if (s == null) return null;
        String name = s.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            StringBuilder allowed = new StringBuilder();
            for (E c : type.getEnumConstants()) allowed.append(allowed.isEmpty() ? "" : ", ").append(c.name());
            throw new IllegalArgumentException("is not one of " + allowed);
        }
    }

    /**
     * A field's value as {@link com.pointregister.catalogue.application.FieldRules} reads it: text, a number, true or
     * false, yyyy-mm-dd, or (MULTI_SELECT) a list from "a; b" or "a, b". FieldRules then checks options and limits.
     */
    public static JsonNode attribute(FieldType type, Object raw) {
        if (raw == null) return null;
        return switch (type) {
            case TEXT, LONG_TEXT, SELECT -> {
                String s = text(raw);
                yield s == null ? null : NODES.stringNode(s);
            }
            case INTEGER, DECIMAL -> {
                BigDecimal n = number(raw);
                yield n == null ? null : NODES.numberNode(n);
            }
            case BOOLEAN -> {
                Boolean b = bool(raw);
                yield b == null ? null : NODES.booleanNode(b);
            }
            case DATE -> {
                LocalDate d = date(raw);
                yield d == null ? null : NODES.stringNode(d.toString());
            }
            case MULTI_SELECT -> {
                String s = text(raw);
                if (s == null) yield null;
                ArrayNode list = NODES.arrayNode();
                for (String part : s.split("[;,]")) {
                    if (!part.isBlank()) list.add(part.trim());
                }
                yield list;
            }
        };
    }

    /** A column key of the sheet's second header row: a common column, or {@code f.<field key>}. */
    public static boolean knownColumn(String key, java.util.Set<String> fieldKeys) {
        if (key == null) return false;
        if (COMMON.contains(key)) return true;
        return key.startsWith(FIELD_PREFIX) && fieldKeys.contains(key.substring(FIELD_PREFIX.length()));
    }

    private static boolean whole(double d) {
        return d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15;
    }
}
