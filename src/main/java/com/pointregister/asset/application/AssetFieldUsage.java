package com.pointregister.asset.application;

import com.pointregister.catalogue.application.FieldUsage;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.*;

/** Options of a choice field held by assets that are not disposed of (a disposed asset's values are history). */
@Component
class AssetFieldUsage implements FieldUsage {
    private final CrudService cs;

    AssetFieldUsage(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public Map<String, Long> optionUses(String sectorCode, String fieldKey, FieldType type, Collection<String> options) {
        if (options == null || options.isEmpty() || !type.hasOptions()) return Map.of();
        String sql = type == FieldType.MULTI_SELECT
                ? """
                SELECT o.v, count(*) FROM asset a,
                     jsonb_array_elements_text(CASE WHEN jsonb_typeof(a.attributes -> :key) = 'array'
                                                    THEN a.attributes -> :key ELSE '[]'::jsonb END) AS o(v)
                WHERE a.sector_code = :sector AND a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND o.v IN (:options)
                GROUP BY o.v"""
                : """
                SELECT a.attributes ->> :key, count(*) FROM asset a
                WHERE a.sector_code = :sector AND a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                  AND a.attributes ->> :key IN (:options)
                GROUP BY 1""";
        Map<String, Long> out = new TreeMap<>();
        cs.sql(sql).param("key", fieldKey).param("sector", sectorCode).param("options", List.copyOf(options))
                .list(r -> new Object[]{r.get(0), r.get(1)})
                .forEach(r -> out.put((String) r[0], ((Number) r[1]).longValue()));
        return out;
    }
}
