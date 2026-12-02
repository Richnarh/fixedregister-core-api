package com.pointregister.catalogue.application;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * A sector template as the repository holds it, {@code templates/<sector>/v<n>.yaml}: the sector, the version, its
 * categories (a tree), fields, features, and the extras an organisation gets with it (a code pattern, evidence
 * rules, maintenance plan templates, the reports it starts with). {@link #parse} reads one; {@link #problems} is the
 * validator the loader and the build run: a file with problems is never loaded.
 * <pre>
 * sector: FLEET
 * name: Fleet and Transport
 * description: ...
 * sortOrder: 30
 * release: PILOT            # PILOT (the pilot list only) or LIVE
 * version: 1
 * notes: First release
 * features: [FUEL_LOG, DRIVERS]
 * codePattern: "{CAT}-{SEQ:5}"
 * categories:
 *   - code: VEHICLES
 *     name: Vehicles
 *     children: [{code: CARS, name: Cars and SUVs}]
 * fields:
 *   - {key: registration_number, label: Registration number, type: TEXT, required: true,
 *      validation: {maxLength: 20}, categories: [VEHICLES]}
 *   - {key: insurance_expiry, label: Insurance expires, type: DATE, tracked: true, categories: [VEHICLES]}
 * evidenceRules:
 *   - {event: REGISTERED, kind: PHOTO, count: 1, categories: [VEHICLES], description: A photo of the vehicle}
 * maintenancePlans:
 *   - {name: Vehicle service, type: PREVENTIVE, categories: [VEHICLES], meter: odometer_km, interval: 5000,
 *      tasks: [Change the oil, {text: Tyre tread, unit: mm}]}
 * reports: [register, by-branch]
 * </pre>
 * No Spring, no database.
 */
public final class SectorTemplateFile {
    static final Pattern SECTOR_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,39}$");
    static final Pattern CATEGORY_CODE = SECTOR_CODE;
    static final Pattern FIELD_KEY = Pattern.compile("^[a-z][a-z0-9_]{1,39}$");
    static final Pattern FILE_NAME = Pattern.compile("^templates/([a-z0-9_]+)/v([0-9]+)\\.yaml$");
    static final int MAX_DEPTH = 4;
    static final Set<String> TYPES = Set.of("TEXT", "LONG_TEXT", "INTEGER", "DECIMAL", "BOOLEAN", "DATE", "SELECT", "MULTI_SELECT");
    static final Set<String> EVENTS = Set.of("REGISTERED", "UPDATED");
    static final Set<String> KINDS = Set.of("PHOTO", "VIDEO", "DOCUMENT");
    static final Set<String> PLAN_TYPES = Set.of("PREVENTIVE", "INSPECTION", "CALIBRATION");
    static final Set<String> PRIORITIES = Set.of("CRITICAL", "HIGH", "NORMAL", "LOW");
    /** The reports of {@code GET /reports/{type}} a template may recommend. */
    static final Set<String> REPORTS = Set.of("register", "by-branch", "by-location", "by-custodian", "missing", "stocktake", "movements",
            "inventory", "audit-pack");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Category(String code, String parent, String name, int sortOrder) {
    }

    public record Field(String key, String label, String type, boolean required, List<String> options, String unit,
                        Map<String, Object> validation, String help, List<String> categories, boolean tracked, int sortOrder) {
    }

    public record EvidenceRule(String event, String kind, int count, List<String> categories, String description) {
    }

    public record Task(String text, String unit) {
    }

    /** A plan each listed category gets, paused until the organisation sets it going (by months, or by a meter). */
    public record PlanTemplate(String name, String type, List<String> categories, Integer months, String meter, Integer interval,
                               String priority, List<Task> tasks) {
    }

    public record Template(String path, String sector, String name, String description, int sortOrder, String release, int version,
                           String notes, List<String> features, String codePattern, List<Category> categories, List<Field> fields,
                           List<EvidenceRule> evidenceRules, List<PlanTemplate> plans, List<String> reports, String hash) {

        /** What the template brings beyond categories and fields, as stored in {@code sector_template.extras}. */
        public String extrasJson() {
            Map<String, Object> out = new LinkedHashMap<>();
            if (codePattern != null) out.put("codePattern", codePattern);
            out.put("evidenceRules", evidenceRules);
            out.put("maintenancePlans", plans);
            out.put("reports", reports);
            return JSON.writeValueAsString(out);
        }
    }

    private SectorTemplateFile() {
    }

    /** Reads a template; a file that is not a template's shape gives a template with what could be read (see {@link #problems}). */
    public static Template parse(String path, String yaml) {
        Object root = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        Map<String, Object> m = root instanceof Map<?, ?> map ? cast(map) : Map.of();
        List<Category> categories = new ArrayList<>();
        flatten(list(m.get("categories")), null, categories);
        List<Field> fields = new ArrayList<>();
        int order = 0;
        for (Object o : list(m.get("fields"))) {
            Map<String, Object> f = o instanceof Map<?, ?> map ? cast(map) : Map.of();
            order += 10;
            fields.add(new Field(str(f.get("key")), str(f.get("label")), upper(f.get("type")), Boolean.TRUE.equals(f.get("required")),
                    strings(f.get("options")), str(f.get("unit")), f.get("validation") instanceof Map<?, ?> v ? cast(v) : Map.of(),
                    str(f.get("help")), strings(f.get("categories")), Boolean.TRUE.equals(f.get("tracked")), order));
        }
        List<EvidenceRule> evidence = new ArrayList<>();
        for (Object o : list(m.get("evidenceRules"))) {
            Map<String, Object> e = o instanceof Map<?, ?> map ? cast(map) : Map.of();
            evidence.add(new EvidenceRule(upper(e.get("event")), upper(e.get("kind")), e.get("count") instanceof Number n ? n.intValue() : 1,
                    strings(e.get("categories")), str(e.get("description"))));
        }
        List<PlanTemplate> plans = new ArrayList<>();
        for (Object o : list(m.get("maintenancePlans"))) {
            Map<String, Object> p = o instanceof Map<?, ?> map ? cast(map) : Map.of();
            List<Task> tasks = new ArrayList<>();
            for (Object t : list(p.get("tasks"))) {
                if (t instanceof Map<?, ?> tm) tasks.add(new Task(str(tm.get("text")), str(tm.get("unit"))));
                else tasks.add(new Task(str(t), null));
            }
            plans.add(new PlanTemplate(str(p.get("name")), p.get("type") == null ? "PREVENTIVE" : upper(p.get("type")),
                    strings(p.get("categories")), integer(p.get("months")), str(p.get("meter")), integer(p.get("interval")),
                    p.get("priority") == null ? "NORMAL" : upper(p.get("priority")), tasks));
        }
        return new Template(path, upper(m.get("sector")), str(m.get("name")), str(m.get("description")),
                m.get("sortOrder") instanceof Number n ? n.intValue() : 0, m.get("release") == null ? "PILOT" : upper(m.get("release")),
                m.get("version") instanceof Number v ? v.intValue() : 0, str(m.get("notes")),
                strings(m.get("features")).stream().map(x -> x.toUpperCase(Locale.ROOT)).toList(), str(m.get("codePattern")), categories,
                fields, evidence, plans, strings(m.get("reports")), hash(yaml));
    }

    /** Everything wrong with the template, each as "path: what"; empty when it may be loaded. */
    public static List<String> problems(Template t, Set<String> knownFeatures) {
        List<String> out = new ArrayList<>();
        java.util.function.Consumer<String> bad = s -> out.add(t.path() + ": " + s);
        java.util.regex.Matcher file = FILE_NAME.matcher(t.path());
        if (!file.matches()) {
            bad.accept("the file is not templates/<sector>/v<n>.yaml");
        } else {
            if (t.sector() == null || !file.group(1).equals(t.sector().toLowerCase(Locale.ROOT))) bad.accept("the folder is not the sector's code in lower case");
            if (t.version() < 1 || !file.group(2).equals(String.valueOf(t.version()))) bad.accept("the file name is not v" + t.version() + ".yaml");
        }
        if (t.sector() == null || !SECTOR_CODE.matcher(t.sector()).matches()) bad.accept("sector: a code like FLEET");
        if (blank(t.name()) || t.name().length() > 80) bad.accept("name: 1 to 80 characters");
        if (blank(t.description()) || t.description().length() > 500) bad.accept("description: 1 to 500 characters");
        if (!Set.of("PILOT", "LIVE").contains(t.release())) bad.accept("release: PILOT or LIVE");
        for (String f : t.features()) if (!knownFeatures.contains(f)) bad.accept("features: " + f + " is not a known feature");
        if (t.codePattern() != null && (t.codePattern().length() > 100 || !t.codePattern().contains("{SEQ"))) {
            bad.accept("codePattern: at most 100 characters, with {SEQ:n} once");
        }
        // the category tree
        Map<String, Category> byCode = new HashMap<>();
        for (Category c : t.categories()) {
            if (c.code() == null || !CATEGORY_CODE.matcher(c.code()).matches()) bad.accept("category " + c.code() + ": a code like VEHICLES");
            if (blank(c.name()) || c.name().length() > 100) bad.accept("category " + c.code() + ": a name of 1 to 100 characters");
            if (byCode.put(c.code(), c) != null) bad.accept("category " + c.code() + " is listed twice");
        }
        if (t.categories().isEmpty()) bad.accept("categories: at least one");
        for (Category c : t.categories()) {
            int depth = 1;
            for (String p = c.parent(); p != null && depth <= MAX_DEPTH; p = byCode.containsKey(p) ? byCode.get(p).parent() : null) depth++;
            if (depth > MAX_DEPTH) bad.accept("category " + c.code() + " is deeper than " + MAX_DEPTH + " levels");
        }
        // the fields
        Set<String> keys = new HashSet<>();
        for (Field f : t.fields()) {
            String where = "field " + f.key() + ": ";
            if (f.key() == null || !FIELD_KEY.matcher(f.key()).matches()) bad.accept(where + "a key like engine_number");
            if (!keys.add(String.valueOf(f.key()))) bad.accept(where + "listed twice");
            if (blank(f.label()) || f.label().length() > 80) bad.accept(where + "a label of 1 to 80 characters");
            if (!TYPES.contains(f.type())) bad.accept(where + "type is one of " + new TreeSet<>(TYPES));
            boolean select = "SELECT".equals(f.type()) || "MULTI_SELECT".equals(f.type());
            if (select && f.options().isEmpty()) bad.accept(where + "a SELECT needs its options");
            if (!select && !f.options().isEmpty()) bad.accept(where + "options are for SELECT and MULTI_SELECT only");
            if (select && new HashSet<>(f.options()).size() != f.options().size()) bad.accept(where + "an option is listed twice");
            if (f.tracked() && !"DATE".equals(f.type())) bad.accept(where + "only a DATE is tracked");
            for (String c : f.categories()) if (!byCode.containsKey(c)) bad.accept(where + "unknown category " + c);
            Object min = f.validation().get("min");
            Object max = f.validation().get("max");
            if (min instanceof Number a && max instanceof Number b && a.doubleValue() > b.doubleValue()) bad.accept(where + "min is above max");
            for (String k : f.validation().keySet()) {
                if (!Set.of("min", "max", "maxLength", "pattern").contains(k)) bad.accept(where + "validation " + k + " is not min, max, maxLength or pattern");
            }
            if (f.validation().get("pattern") instanceof String p) {
                try {
                    Pattern.compile(p);
                } catch (RuntimeException e) {
                    bad.accept(where + "pattern does not compile");
                }
            }
        }
        // the extras
        for (EvidenceRule e : t.evidenceRules()) {
            if (!EVENTS.contains(e.event())) bad.accept("evidence rule: event is REGISTERED or UPDATED");
            if (e.kind() != null && !KINDS.contains(e.kind())) bad.accept("evidence rule: kind is PHOTO, VIDEO or DOCUMENT");
            if (e.count() < 1 || e.count() > 10) bad.accept("evidence rule: count is 1 to 10");
            if (e.description() != null && e.description().length() > 200) bad.accept("evidence rule: a description of at most 200 characters");
            for (String c : e.categories()) if (!byCode.containsKey(c)) bad.accept("evidence rule: unknown category " + c);
        }
        Set<String> planNames = new HashSet<>();
        for (PlanTemplate p : t.plans()) {
            String where = "maintenance plan " + p.name() + ": ";
            if (blank(p.name()) || p.name().length() > 120) bad.accept(where + "a name of 1 to 120 characters");
            if (!planNames.add(String.valueOf(p.name()))) bad.accept(where + "listed twice");
            if (!PLAN_TYPES.contains(p.type())) bad.accept(where + "type is PREVENTIVE, INSPECTION or CALIBRATION");
            if (!PRIORITIES.contains(p.priority())) bad.accept(where + "priority is CRITICAL, HIGH, NORMAL or LOW");
            if (p.categories().isEmpty()) bad.accept(where + "at least one category");
            for (String c : p.categories()) if (!byCode.containsKey(c)) bad.accept(where + "unknown category " + c);
            boolean calendar = p.months() != null;
            boolean meter = p.meter() != null || p.interval() != null;
            if (calendar == meter) bad.accept(where + "either months, or a meter and its interval");
            if (calendar && (p.months() < 1 || p.months() > 120)) bad.accept(where + "months is 1 to 120");
            if (meter) {
                Field f = t.fields().stream().filter(x -> x.key() != null && x.key().equals(p.meter())).findFirst().orElse(null);
                if (f == null || !Set.of("INTEGER", "DECIMAL").contains(f.type())) bad.accept(where + "the meter is a number field of the template");
                if (p.interval() == null || p.interval() < 1) bad.accept(where + "the interval is a positive number");
            }
            if (p.tasks().isEmpty() || p.tasks().size() > 30) bad.accept(where + "1 to 30 tasks");
            for (Task task : p.tasks()) if (blank(task.text()) || task.text().length() > 200) bad.accept(where + "a task of 1 to 200 characters");
        }
        for (String r : t.reports()) if (!REPORTS.contains(r)) bad.accept("reports: " + r + " is not a report");
        return out;
    }

    /** The SHA-256 of the file, its line ends made Unix's (a checkout on Windows gives the same hash). */
    static String hash(String yaml) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(yaml.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- reading the YAML

    private static void flatten(List<Object> nodes, String parent, List<Category> out) {
        int order = 0;
        for (Object o : nodes) {
            Map<String, Object> c = o instanceof Map<?, ?> map ? cast(map) : Map.of();
            order += 10;
            String code = upper(c.get("code"));
            out.add(new Category(code, parent, str(c.get("name")), order));
            flatten(list(c.get("children")), code, out);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        for (Object x : list(o)) out.add(String.valueOf(x));
        return out;
    }

    private static String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).strip();
        return s.isEmpty() ? null : s;
    }

    private static String upper(Object o) {
        String s = str(o);
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static Integer integer(Object o) {
        return o instanceof Number n ? n.intValue() : null;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
