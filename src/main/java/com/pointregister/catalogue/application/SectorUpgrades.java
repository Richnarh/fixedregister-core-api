package com.pointregister.catalogue.application;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Upgrade offers between template versions: what a newer version adds (categories, fields, maintenance plans,
 * evidence rules) and the sentence the offer shows ("3 new fields for Healthcare"). No Spring, no database.
 */
public final class SectorUpgrades {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A newer version the organisation may take: what it adds, by name. */
    public record Offer(String sectorCode, String name, int fromVersion, int toVersion, String notes, List<String> newCategories,
                        List<String> newFields, List<String> newPlans, int newEvidenceRules, String summary) {
    }

    /** {@code version}: the version offered (409 VERSION_CONFLICT when a newer one came out); {@code action}: ACCEPT or SKIP. */
    public record Decision(Integer version, String action) {
    }

    private SectorUpgrades() {
    }

    /** The extras of a template, as stored ({@code {}} for one with none). */
    static SectorSetUp.Extras extras(String json) {
        if (json == null || json.isBlank()) return SectorSetUp.Extras.none();
        JsonNode n = JSON.readTree(json);
        List<SectorTemplateFile.EvidenceRule> evidence = new ArrayList<>();
        for (JsonNode e : n.path("evidenceRules")) {
            evidence.add(new SectorTemplateFile.EvidenceRule(text(e, "event"), text(e, "kind"), e.path("count").asInt(1), strings(e.path("categories")),
                    text(e, "description")));
        }
        List<SectorTemplateFile.PlanTemplate> plans = new ArrayList<>();
        for (JsonNode p : n.path("maintenancePlans")) {
            List<SectorTemplateFile.Task> tasks = new ArrayList<>();
            for (JsonNode t : p.path("tasks")) tasks.add(new SectorTemplateFile.Task(text(t, "text"), text(t, "unit")));
            plans.add(new SectorTemplateFile.PlanTemplate(text(p, "name"), text(p, "type"), strings(p.path("categories")),
                    p.path("months").isNumber() ? p.path("months").asInt() : null, text(p, "meter"),
                    p.path("interval").isNumber() ? p.path("interval").asInt() : null, text(p, "priority"), tasks));
        }
        return new SectorSetUp.Extras(text(n, "codePattern"), evidence, plans, strings(n.path("reports")));
    }

    /** What {@code next} adds to {@code old}: plans by name, evidence rules not already there; the code pattern is not offered again. */
    static SectorSetUp.Extras added(SectorSetUp.Extras old, SectorSetUp.Extras next) {
        List<String> oldPlans = old.maintenancePlans().stream().map(SectorTemplateFile.PlanTemplate::name).toList();
        return new SectorSetUp.Extras(null,
                next.evidenceRules().stream().filter(e -> !old.evidenceRules().contains(e)).toList(),
                next.maintenancePlans().stream().filter(p -> !oldPlans.contains(p.name())).toList(),
                next.reports().stream().filter(r -> !old.reports().contains(r)).toList());
    }

    /** "3 new fields, 1 new category and 2 maintenance plans for Healthcare"; "Updates for Healthcare" when nothing is new. */
    static String summary(String sector, int categories, int fields, SectorSetUp.Extras added) {
        List<String> parts = new ArrayList<>();
        if (fields > 0) parts.add(fields + (fields == 1 ? " new field" : " new fields"));
        if (categories > 0) parts.add(categories + (categories == 1 ? " new category" : " new categories"));
        int plans = added.maintenancePlans().size();
        if (plans > 0) parts.add(plans + (plans == 1 ? " maintenance plan" : " maintenance plans"));
        int rules = added.evidenceRules().size();
        if (rules > 0) parts.add(rules + (rules == 1 ? " evidence rule" : " evidence rules"));
        if (parts.isEmpty()) return "Updates for " + sector;
        String joined = parts.size() == 1 ? parts.getFirst()
                : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
        return joined + " for " + sector;
    }

    private static String text(JsonNode n, String key) {
        JsonNode v = n.path(key);
        return v.isMissingNode() || v.isNull() ? null : v.asString();
    }

    private static List<String> strings(JsonNode n) {
        List<String> out = new ArrayList<>();
        for (JsonNode x : n) out.add(x.asString());
        return out;
    }
}
