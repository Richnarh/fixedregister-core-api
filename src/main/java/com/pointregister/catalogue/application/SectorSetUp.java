package com.pointregister.catalogue.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a sector template brings beyond categories and fields, applied by the module that owns it when an
 * organisation enables the sector or takes a newer version: the asset module sets the code pattern and the evidence
 * rules, the maintenance module the plan templates. The catalogue calls every implementation in its own transaction
 * (the organisation bound, its owner or admin signed in), after the categories and fields exist.
 */
public interface SectorSetUp {

    /**
     * The template's extras ({@code sector_template.extras}); on an upgrade only those new since the organisation's
     * version.
     */
    record Extras(String codePattern, List<SectorTemplateFile.EvidenceRule> evidenceRules, List<SectorTemplateFile.PlanTemplate> maintenancePlans,
                  List<String> reports) {
        public static Extras none() {
            return new Extras(null, List.of(), List.of(), List.of());
        }

        public boolean isEmpty() {
            return codePattern == null && evidenceRules.isEmpty() && maintenancePlans.isEmpty();
        }
    }

    /**
     * Applies the extras. {@code categories}: the organisation's category ids of this sector by template code (those
     * just added and those it had). {@code upgrade}: a newer version over one the organisation had (the organisation's
     * own settings, such as a code pattern it changed, are then left alone).
     */
    void apply(UUID organisationId, String sectorCode, Extras extras, Map<String, UUID> categories, boolean upgrade);
}
