package com.pointregister.view.application;

import com.pointregister.catalogue.application.CatalogueDeleteRules;
import com.pointregister.catalogue.application.CatalogueUsage;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Saved views (private and shared) that filter by a category, or filter by or show a field. A view with no sector may
 * show a field key of any sector, so it counts for each.
 */
@Component
class SavedViewCatalogueUsage implements CatalogueUsage {
    private final CrudService cs;

    SavedViewCatalogueUsage(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Use> categoryUses(String sectorCode, UUID categoryId) {
        return uses(cs.sql("SELECT count(*) FROM saved_view WHERE deleted_at IS NULL AND filters ->> 'categoryId' = :id")
                .param("id", categoryId.toString()).scalar(Long.class));
    }

    @Override
    public List<Use> fieldUses(String sectorCode, String fieldKey) {
        return uses(cs.sql("""
                        SELECT count(*) FROM saved_view
                        WHERE deleted_at IS NULL AND (filters ->> 'sector' IS NULL OR filters ->> 'sector' = :sector)
                          AND ((jsonb_typeof(filters -> 'attributes') = 'object' AND jsonb_exists(filters -> 'attributes', :key))
                               OR jsonb_exists(columns, 'attr:' || :key))""")
                .param("sector", sectorCode).param("key", fieldKey).scalar(Long.class));
    }

    private static List<Use> uses(Long n) {
        List<Use> out = new ArrayList<>();
        if (n != null && n > 0) out.add(new Use("SAVED_VIEWS", CatalogueDeleteRules.count(n, "saved view", "saved views"), n));
        return out;
    }
}
