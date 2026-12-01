package com.pointregister.asset.application;

import com.pointregister.catalogue.application.CatalogueDeleteRules;
import com.pointregister.catalogue.application.CatalogueUsage;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The register's uses of a category or field: assets that have it now (deleted and disposed ones too), assets that
 * had it once (their history), evidence rules, and imports checked but not yet imported. Inventory snapshots need no
 * check of their own: an asset in a snapshot of a category has that category in its history. (jsonb_exists, not the
 * ? operator, which JDBC takes for a parameter.)
 */
@Component
class AssetCatalogueUsage implements CatalogueUsage {
    private final CrudService cs;

    AssetCatalogueUsage(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Use> categoryUses(String sectorCode, UUID categoryId) {
        String id = categoryId.toString();
        List<Use> out = new ArrayList<>();
        add(out, "ASSETS", "asset", "assets", count("""
                SELECT count(*) FROM asset WHERE sector_code = :sector AND category_id = CAST(:id AS uuid)""", sectorCode, id));
        // REGISTERED holds "categoryId": id; UPDATED holds "categoryId": [old, new]
        add(out, "ASSET_HISTORY", "asset's history", "assets' history", count("""
                SELECT count(DISTINCT e.asset_id) FROM asset_event e JOIN asset a ON a.id = e.asset_id
                WHERE a.sector_code = :sector AND a.category_id <> CAST(:id AS uuid)
                  AND (e.data ->> 'categoryId' = :id
                       OR (jsonb_typeof(e.data -> 'categoryId') = 'array' AND jsonb_exists(e.data -> 'categoryId', :id)))""",
                sectorCode, id));
        add(out, "EVIDENCE_RULES", "evidence rule", "evidence rules", count("""
                SELECT count(*) FROM evidence_rule
                WHERE sector_code = :sector AND category_id = CAST(:id AS uuid) AND deleted_at IS NULL""", sectorCode, id));
        return out;
    }

    @Override
    public List<Use> fieldUses(String sectorCode, String fieldKey) {
        List<Use> out = new ArrayList<>();
        add(out, "ASSETS", "asset", "assets", count("""
                SELECT count(*) FROM asset WHERE sector_code = :sector AND jsonb_exists(attributes, :id)""", sectorCode, fieldKey));
        // the ledger records each value as "attributes.<key>"
        add(out, "ASSET_HISTORY", "asset's history", "assets' history", count("""
                SELECT count(DISTINCT e.asset_id) FROM asset_event e JOIN asset a ON a.id = e.asset_id
                WHERE a.sector_code = :sector AND NOT jsonb_exists(a.attributes, :id)
                  AND jsonb_exists(e.data, 'attributes.' || :id)""", sectorCode, fieldKey));
        // a checked import is committed later from its file, with the columns it had when checked
        long imports = cs.sql("""
                        SELECT count(*) FROM import_job WHERE sector_code = :sector AND status = 'VALIDATED' AND deleted_at IS NULL""")
                .param("sector", sectorCode).scalar(Long.class);
        add(out, "IMPORTS", "import waiting", "imports waiting", imports);
        return out;
    }

    private static void add(List<Use> out, String code, String one, String many, long n) {
        if (n > 0) out.add(new Use(code, CatalogueDeleteRules.count(n, one, many), n));
    }

    private long count(String sql, String sector, String id) {
        Long n = cs.sql(sql).param("sector", sector).param("id", id).scalar(Long.class);
        return n == null ? 0 : n;
    }
}
