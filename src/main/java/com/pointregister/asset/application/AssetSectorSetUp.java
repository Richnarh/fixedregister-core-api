package com.pointregister.asset.application;

import com.pointregister.catalogue.application.SectorSetUp;
import com.pointregister.catalogue.application.SectorTemplateFile;
import com.pointregister.config.Auditor;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.JavaUtils;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * A sector template's part for the register: the code pattern of the sector's assets (when the organisation has none
 * of its own for the sector) and the evidence rules, one per category named (or for the whole sector).
 */
@Component
class AssetSectorSetUp implements SectorSetUp {
    private final CrudService cs;

    AssetSectorSetUp(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public void apply(UUID organisationId, String sectorCode, Extras extras, Map<String, UUID> categories, boolean upgrade) {
        String by = Auditor.current();
        if (extras.codePattern() != null && !upgrade) {
            AssetCodes.checkPattern(extras.codePattern());
            cs.sql("""
                            INSERT INTO code_pattern (id, organisation_id, sector_code, pattern, created_at, created_by)
                            VALUES (:id, :org, :sector, :pattern, now(), :by)
                            ON CONFLICT DO NOTHING""")
                    .param("id", JavaUtils.genId()).param("org", organisationId).param("sector", sectorCode)
                    .param("pattern", extras.codePattern()).param("by", by).update();
        }
        for (SectorTemplateFile.EvidenceRule e : extras.evidenceRules()) {
            if (e.categories().isEmpty()) {
                insert(organisationId, sectorCode, null, e, by);
            } else {
                for (String code : e.categories()) {
                    UUID category = categories.get(code);
                    // a category the organisation removed takes no rule
                    if (category != null) insert(organisationId, sectorCode, category, e, by);
                }
            }
        }
    }

    private void insert(UUID organisationId, String sectorCode, UUID categoryId, SectorTemplateFile.EvidenceRule e, String by) {
        cs.sql("""
                        INSERT INTO evidence_rule (id, organisation_id, sector_code, category_id, event_type, media_kind, min_count,
                                                   description, active, created_at, created_by)
                        VALUES (:id, :org, :sector, :category, :event, :kind, :count, :description, true, now(), :by)""")
                .param("id", JavaUtils.genId()).param("org", organisationId).param("sector", sectorCode).param("category", categoryId)
                .param("event", e.event()).param("kind", e.kind()).param("count", e.count()).param("description", e.description())
                .param("by", by).update();
    }
}
