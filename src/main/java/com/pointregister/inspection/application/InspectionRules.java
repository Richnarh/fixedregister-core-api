package com.pointregister.inspection.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.*;

/** The pure rules of inspection checklists: the items, how an answer passes or fails, and what completing needs. */
final class InspectionRules {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final int MAX_ITEMS = 200;
    static final int MAX_PHOTOS = 10;

    enum Type { CHECK, PASS_FAIL, NUMBER, TEXT, CHOICE, PHOTO }

    /**
     * One item of a checklist. CHECK: ticked passes. PASS_FAIL: PASS, FAIL or NA. NUMBER: a reading, failing outside
     * {@code min}..{@code max}. CHOICE: one of {@code options}, failing when in {@code failValues}. TEXT: a note. PHOTO:
     * photos only. {@code photoRequired}: completing needs a photo; {@code raiseFault}: a failure reports a fault on the
     * asset inspected.
     */
    record Item(String key, String label, Type type, boolean required, boolean photoRequired, List<String> options, List<String> failValues,
                String unit, BigDecimal min, BigDecimal max, boolean raiseFault) {
    }

    /** An answer as recorded. */
    record Answer(String key, String value, Boolean passed, int photos) {
    }

    private InspectionRules() {
    }

    /**
     * A checklist's items checked and normalised. 400 {@code ITEMS_INVALID} (none, more than {@link #MAX_ITEMS}, a key
     * not lower_snake_case or used twice, no label, a choice without options, limits the wrong way round).
     */
    static List<Item> items(List<Item> in) {
        if (in == null || in.isEmpty() || in.size() > MAX_ITEMS) throw bad("A checklist has between 1 and " + MAX_ITEMS + " items.");
        Set<String> keys = new HashSet<>();
        List<Item> out = new ArrayList<>();
        for (Item i : in) {
            if (i == null) throw bad("An item is empty.");
            String key = i.key() == null ? "" : i.key().strip();
            if (!key.matches("^[a-z][a-z0-9_]{0,39}$")) throw bad("Item keys are lower_snake_case, up to 40 characters: " + key);
            if (!keys.add(key)) throw bad("The key " + key + " is used twice.");
            String label = i.label() == null ? "" : i.label().strip();
            if (label.isEmpty() || label.length() > 200) throw bad("Give each item a label of up to 200 characters.");
            Type type = i.type() == null ? Type.CHECK : i.type();
            List<String> options = clean(i.options());
            List<String> fail = clean(i.failValues());
            if (options.size() > 50 || options.stream().anyMatch(o -> o.length() > 100)) throw bad("At most 50 options of up to 100 characters.");
            if (type == Type.CHOICE && options.isEmpty()) throw bad("The choice " + key + " needs its options.");
            if (!options.containsAll(fail)) throw bad("The failing values of " + key + " must be among its options.");
            if (i.min() != null && i.max() != null && i.min().compareTo(i.max()) > 0) throw bad("The limits of " + key + " are the wrong way round.");
            String unit = i.unit() == null || i.unit().isBlank() ? null : i.unit().strip();
            if (unit != null && unit.length() > 20) throw bad("A unit has up to 20 characters.");
            out.add(new Item(key, label, type, i.required(), i.photoRequired() || type == Type.PHOTO && i.required(), options, fail, unit,
                    type == Type.NUMBER ? i.min() : null, type == Type.NUMBER ? i.max() : null, i.raiseFault()));
        }
        return out;
    }

    private static List<String> clean(List<String> values) {
        if (values == null) return List.of();
        return values.stream().filter(Objects::nonNull).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }

    /**
     * An answer's value checked against its item and whether it passes: null when the item has no pass or fail (text,
     * photo, a not-applicable PASS_FAIL, an empty value). 400 {@code ANSWER_INVALID}.
     */
    static Boolean evaluate(Item item, String value) {
        String v = value == null ? null : value.strip();
        if (v == null || v.isEmpty()) return null;
        if (v.length() > 2000) throw answer(item, "at most 2000 characters");
        return switch (item.type()) {
            case CHECK -> switch (v.toLowerCase(Locale.ROOT)) {
                case "true", "yes", "1" -> true;
                case "false", "no", "0" -> false;
                default -> throw answer(item, "true or false");
            };
            case PASS_FAIL -> switch (v.toUpperCase(Locale.ROOT)) {
                case "PASS" -> true;
                case "FAIL" -> false;
                case "NA" -> null;
                default -> throw answer(item, "PASS, FAIL or NA");
            };
            case NUMBER -> {
                BigDecimal n;
                try {
                    n = new BigDecimal(v);
                } catch (NumberFormatException e) {
                    throw answer(item, "a number");
                }
                yield (item.min() == null || n.compareTo(item.min()) >= 0) && (item.max() == null || n.compareTo(item.max()) <= 0);
            }
            case CHOICE -> {
                if (!item.options().contains(v)) throw answer(item, "one of " + String.join(", ", item.options()));
                yield !item.failValues().contains(v);
            }
            case TEXT -> {
                if (v.length() > 2000) throw answer(item, "at most 2000 characters");
                yield null;
            }
            case PHOTO -> null;
        };
    }

    private static ApiError answer(Item item, String expected) {
        return new ApiError(HttpStatus.BAD_REQUEST, item.label() + ": give " + expected + ".", "ANSWER_INVALID", Map.of("key", item.key()));
    }

    /** The keys of the items still needed to complete: required and unanswered, or needing a photo they lack. */
    static List<String> missing(List<Item> items, Map<String, Answer> answers) {
        List<String> out = new ArrayList<>();
        for (Item i : items) {
            Answer a = answers.get(i.key());
            boolean answered = a != null && (i.type() == Type.PHOTO ? a.photos() > 0 : a.value() != null && !a.value().isBlank());
            boolean photo = !i.photoRequired() || a != null && a.photos() > 0;
            if (i.required() && !answered || !photo) out.add(i.key());
        }
        return out;
    }

    /** Passed and failed items, and the result: FAIL when any item failed. */
    record Outcome(int passed, int failed, boolean pass) {
    }

    static Outcome outcome(Map<String, Answer> answers) {
        int p = 0;
        int f = 0;
        for (Answer a : answers.values()) {
            if (Boolean.TRUE.equals(a.passed())) p++;
            else if (Boolean.FALSE.equals(a.passed())) f++;
        }
        return new Outcome(p, f, f == 0);
    }

    static String number(int year, long n) {
        return String.format("INS-%d-%05d", year, n);
    }

    static String toJson(List<Item> items) {
        return JSON.writeValueAsString(items);
    }

    static List<Item> fromJson(String json) {
        return JSON.readValue(json, new TypeReference<List<Item>>() {
        });
    }

    private static ApiError bad(String message) {
        return new ApiError(HttpStatus.BAD_REQUEST, message, "ITEMS_INVALID");
    }
}
