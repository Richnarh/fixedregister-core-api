package com.fixedregister.catalogue.application;

import com.fixedregister.catalogue.domain.FieldType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The rules of the field types, in one place: which settings each type takes ({@link #checkSettings}) and which values
 * an asset's {@code attributes} may hold ({@link #checkValues}). Pure functions, no database.
 *
 * <table>
 *   <caption>Types, settings and values</caption>
 *   <tr><th>Type</th><th>Settings ({@code validation})</th><th>Value</th></tr>
 *   <tr><td>TEXT, LONG_TEXT</td><td>maxLength, pattern</td><td>a string, trimmed; at most 255 / 4000 characters
 *   unless maxLength says less; the whole value must match the pattern</td></tr>
 *   <tr><td>INTEGER</td><td>min, max</td><td>a whole number</td></tr>
 *   <tr><td>DECIMAL</td><td>min, max</td><td>a number</td></tr>
 *   <tr><td>BOOLEAN</td><td>none</td><td>true or false</td></tr>
 *   <tr><td>DATE</td><td>min, max (yyyy-mm-dd)</td><td>a yyyy-mm-dd string</td></tr>
 *   <tr><td>SELECT</td><td>none; options required</td><td>one of the options (any case; stored as the option)</td></tr>
 *   <tr><td>MULTI_SELECT</td><td>none; options required</td><td>a list of distinct options</td></tr>
 * </table>
 * A null value, an empty string and an empty list all mean "not filled in".
 */
public final class FieldRules {
    public static final int TEXT_MAX = 255;
    public static final int LONG_TEXT_MAX = 4000;
    public static final int MAX_OPTIONS = 200;
    public static final int OPTION_MAX = 100;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private FieldRules() {
    }

    /** A field as the rules see it. {@code validation} is the settings object (never null: empty for none). */
    public record Spec(String key, String label, FieldType type, boolean required, List<String> options, JsonNode validation) {
        public Spec {
            options = options == null ? List.of() : List.copyOf(options);
            validation = validation == null || validation.isNull() ? NODES.objectNode() : validation;
        }
    }

    /** Field settings that do not fit the type; {@code message} says which and why. */
    public static final class SettingsException extends RuntimeException {
        public SettingsException(String message) {
            super(message);
        }
    }

    /** The settings of a field, checked and normalised. */
    public record Settings(List<String> options, ObjectNode validation) {
    }

    /**
     * Checks a field's options and validation settings against its type, and returns them normalised (options trimmed,
     * settings with only the keys the type takes).
     *
     * @throws SettingsException when they do not fit
     */
    public static Settings checkSettings(FieldType type, List<String> options, JsonNode validation) {
        if (type == null) throw new SettingsException("type is required");
        List<String> cleanOptions = new ArrayList<>();
        if (type.hasOptions()) {
            if (options == null || options.isEmpty()) throw new SettingsException("a " + type + " field needs options");
            if (options.size() > MAX_OPTIONS) throw new SettingsException("at most " + MAX_OPTIONS + " options");
            Set<String> seen = new HashSet<>();
            for (String o : options) {
                String option = o == null ? "" : o.trim();
                if (option.isEmpty()) throw new SettingsException("options cannot be blank");
                if (option.length() > OPTION_MAX) throw new SettingsException("an option is at most " + OPTION_MAX + " characters");
                if (!seen.add(option.toLowerCase(Locale.ROOT))) throw new SettingsException("option '" + option + "' is listed twice");
                cleanOptions.add(option);
            }
        } else if (options != null && !options.isEmpty()) {
            throw new SettingsException("only SELECT and MULTI_SELECT fields have options");
        }

        ObjectNode in = validation == null || validation.isNull() ? NODES.objectNode()
                : validation instanceof ObjectNode o ? o : null;
        if (in == null) throw new SettingsException("validation must be an object");
        Set<String> allowed = switch (type) {
            case TEXT, LONG_TEXT -> Set.of("maxLength", "pattern");
            case INTEGER, DECIMAL, DATE -> Set.of("min", "max");
            case BOOLEAN, SELECT, MULTI_SELECT -> Set.of();
        };
        for (String name : in.propertyNames()) {
            if (!allowed.contains(name)) throw new SettingsException("a " + type + " field has no '" + name + "' setting");
        }
        ObjectNode out = NODES.objectNode();
        switch (type) {
            case TEXT, LONG_TEXT -> {
                int limit = type == FieldType.TEXT ? TEXT_MAX : LONG_TEXT_MAX;
                if (in.has("maxLength")) {
                    JsonNode n = in.get("maxLength");
                    if (!n.isIntegralNumber() || n.asLong() < 1 || n.asLong() > limit) {
                        throw new SettingsException("maxLength must be a whole number from 1 to " + limit);
                    }
                    out.put("maxLength", n.asInt());
                }
                if (in.has("pattern")) {
                    JsonNode n = in.get("pattern");
                    if (!n.isString() || n.asString().isBlank() || n.asString().length() > 200) {
                        throw new SettingsException("pattern must be a regular expression of at most 200 characters");
                    }
                    try {
                        Pattern.compile(n.asString());
                    } catch (PatternSyntaxException e) {
                        throw new SettingsException("pattern is not a valid regular expression");
                    }
                    out.put("pattern", n.asString());
                }
            }
            case INTEGER, DECIMAL -> {
                BigDecimal min = number(in, "min", type == FieldType.INTEGER);
                BigDecimal max = number(in, "max", type == FieldType.INTEGER);
                if (min != null && max != null && min.compareTo(max) > 0) throw new SettingsException("min is greater than max");
                if (min != null) out.put("min", min);
                if (max != null) out.put("max", max);
            }
            case DATE -> {
                LocalDate min = date(in, "min");
                LocalDate max = date(in, "max");
                if (min != null && max != null && min.isAfter(max)) throw new SettingsException("min is after max");
                if (min != null) out.put("min", min.toString());
                if (max != null) out.put("max", max.toString());
            }
            default -> {
            }
        }
        return new Settings(List.copyOf(cleanOptions), out);
    }

    /** The result of checking an asset's attributes: the stored form and the errors by field key (empty: valid). */
    public record Result(ObjectNode attributes, Map<String, String> errors) {
        public boolean valid() {
            return errors.isEmpty();
        }
    }

    /**
     * Checks an asset's {@code attributes} against the fields of its category. Keys the category has no field for are
     * errors; a required field left empty is an error; each value must fit its type and settings. The returned
     * attributes hold only filled-in fields, normalised (trimmed text, options as spelt in the field).
     */
    public static Result checkValues(List<Spec> fields, JsonNode attributes) {
        Map<String, String> errors = new LinkedHashMap<>();
        ObjectNode out = NODES.objectNode();
        ObjectNode in;
        if (attributes == null || attributes.isNull()) in = NODES.objectNode();
        else if (attributes instanceof ObjectNode o) in = o;
        else return new Result(out, Map.of("attributes", "must be an object"));

        Map<String, Spec> byKey = new LinkedHashMap<>();
        for (Spec f : fields) byKey.put(f.key(), f);
        for (String key : in.propertyNames()) {
            if (!byKey.containsKey(key)) errors.put(key, "is not a field of this category");
        }
        for (Spec f : fields) {
            JsonNode value = in.get(f.key());
            if (empty(value)) {
                if (f.required()) errors.put(f.key(), f.label() + " is required");
                continue;
            }
            try {
                out.set(f.key(), value(f, value));
            } catch (IllegalArgumentException e) {
                errors.put(f.key(), f.label() + " " + e.getMessage());
            }
        }
        return new Result(out, Collections.unmodifiableMap(errors));
    }

    private static JsonNode value(Spec f, JsonNode v) {
        JsonNode s = f.validation();
        return switch (f.type()) {
            case TEXT, LONG_TEXT -> {
                if (!v.isString()) throw new IllegalArgumentException("must be text");
                String text = v.asString().trim();
                int limit = s.has("maxLength") ? s.get("maxLength").asInt() : f.type() == FieldType.TEXT ? TEXT_MAX : LONG_TEXT_MAX;
                if (text.length() > limit) throw new IllegalArgumentException("is at most " + limit + " characters");
                if (s.has("pattern") && !Pattern.compile(s.get("pattern").asString()).matcher(text).matches()) {
                    throw new IllegalArgumentException("is not in the expected format");
                }
                yield NODES.stringNode(text);
            }
            case INTEGER, DECIMAL -> {
                if (!v.isNumber()) throw new IllegalArgumentException("must be a number");
                BigDecimal n = v.decimalValue();
                if (f.type() == FieldType.INTEGER) {
                    if (n.stripTrailingZeros().scale() > 0) throw new IllegalArgumentException("must be a whole number");
                    if (n.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw new IllegalArgumentException("is too large");
                }
                if (s.has("min") && n.compareTo(s.get("min").decimalValue()) < 0) {
                    throw new IllegalArgumentException("must be at least " + s.get("min").decimalValue().toPlainString());
                }
                if (s.has("max") && n.compareTo(s.get("max").decimalValue()) > 0) {
                    throw new IllegalArgumentException("must be at most " + s.get("max").decimalValue().toPlainString());
                }
                yield f.type() == FieldType.INTEGER ? NODES.numberNode(n.longValueExact()) : NODES.numberNode(n);
            }
            case BOOLEAN -> {
                if (!v.isBoolean()) throw new IllegalArgumentException("must be true or false");
                yield v;
            }
            case DATE -> {
                LocalDate d;
                try {
                    if (!v.isString()) throw new DateTimeParseException("not text", "", 0);
                    d = LocalDate.parse(v.asString().trim());
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("must be a date (yyyy-mm-dd)");
                }
                if (s.has("min") && d.isBefore(LocalDate.parse(s.get("min").asString()))) {
                    throw new IllegalArgumentException("must be on or after " + s.get("min").asString());
                }
                if (s.has("max") && d.isAfter(LocalDate.parse(s.get("max").asString()))) {
                    throw new IllegalArgumentException("must be on or before " + s.get("max").asString());
                }
                yield NODES.stringNode(d.toString());
            }
            case SELECT -> {
                if (!v.isString()) throw new IllegalArgumentException("must be one of the options");
                yield NODES.stringNode(option(f, v.asString()));
            }
            case MULTI_SELECT -> {
                if (!v.isArray()) throw new IllegalArgumentException("must be a list of options");
                ArrayNode list = NODES.arrayNode();
                Set<String> seen = new HashSet<>();
                for (JsonNode item : v) {
                    if (!item.isString()) throw new IllegalArgumentException("must be a list of options");
                    String option = option(f, item.asString());
                    if (!seen.add(option)) throw new IllegalArgumentException("lists '" + option + "' twice");
                    list.add(option);
                }
                yield list;
            }
        };
    }

    private static String option(Spec f, String value) {
        String wanted = value.trim();
        for (String option : f.options()) {
            if (option.equalsIgnoreCase(wanted)) return option;
        }
        throw new IllegalArgumentException("'" + wanted + "' is not one of the options");
    }

    private static boolean empty(JsonNode v) {
        return v == null || v.isNull() || (v.isString() && v.asString().isBlank()) || (v.isArray() && v.isEmpty());
    }

    private static BigDecimal number(ObjectNode in, String name, boolean whole) {
        if (!in.has(name)) return null;
        JsonNode n = in.get(name);
        if (!n.isNumber() || (whole && n.decimalValue().stripTrailingZeros().scale() > 0)) {
            throw new SettingsException(name + " must be " + (whole ? "a whole number" : "a number"));
        }
        return n.decimalValue();
    }

    private static LocalDate date(ObjectNode in, String name) {
        if (!in.has(name)) return null;
        try {
            return LocalDate.parse(in.get(name).asString());
        } catch (DateTimeParseException e) {
            throw new SettingsException(name + " must be a date (yyyy-mm-dd)");
        }
    }

    /** The options of a field as stored in its jsonb column. */
    public static List<String> options(String json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        for (JsonNode n : JSON.readTree(json)) out.add(n.asString());
        return out;
    }
}
