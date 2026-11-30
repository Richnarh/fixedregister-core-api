package com.pointregister.sync.application;

import java.util.List;

/**
 * The syncable tables, as SQL: what of each a device may see ({@code live}, a condition on the row {@code t}) and what
 * it receives of it ({@code data}). The scope parameters are {@code :allBranches} / {@code :paths} (the member's
 * branches and those below them) and {@code :sectors} (the sectors the member reaches that are active).
 * <p>
 * Raw SQL by necessity: one generic reader over fifteen tables of seven modules, with ltree reach. Nothing here writes
 * those tables.
 */
final class SyncFeed {
    /** One syncable table. {@code orgColumn}: the column holding the organisation's id. */
    record Table(String entity, String table, String orgColumn, String live, String data) {
    }

    /** Columns no device needs: the tenant, the feed's own numbers, who wrote it. */
    static final String CLEAN = " - 'organisation_id' - 'change_seq' - 'change_txid' - 'created_by' - 'updated_by' - 'deleted_at'";

    static String branchReach(String column) {
        return "(:allBranches OR " + column + " IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org "
                + "AND b.path <@ ANY(CAST(:paths AS ltree[]))))";
    }

    static String sectorReach(String column) {
        return column + " IN (:sectors)";
    }

    /** An asset the device sees: in reach, of a sector it sees, still in the organisation, not removed. */
    static String assetLive(String a) {
        return a + ".deleted_at IS NULL AND " + branchReach(a + ".branch_id") + " AND " + sectorReach(a + ".sector_code")
                + " AND " + a + ".status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')";
    }

    /**
     * A movement the device sees: open, from or to a branch in reach, and (as on the web) carrying an asset of a sector
     * the device sees.
     */
    static String movementLive(String m) {
        return m + ".deleted_at IS NULL AND " + m + ".status NOT IN ('COMPLETED', 'CANCELLED') AND (" + branchReach(m + ".from_branch_id")
                + " OR (" + m + ".to_branch_id IS NOT NULL AND " + branchReach(m + ".to_branch_id") + ")) AND EXISTS (SELECT 1 FROM "
                + "movement_item mi JOIN asset ma ON ma.id = mi.asset_id WHERE mi.movement_id = " + m + ".id AND mi.deleted_at IS NULL AND "
                + sectorReach("ma.sector_code") + ")";
    }

    /** An item of a movement the device sees, of an asset of a sector it sees. */
    static String itemLive(String t) {
        return "EXISTS (SELECT 1 FROM movement m WHERE m.id = " + t + ".movement_id AND " + movementLive("m") + ") "
                + "AND EXISTS (SELECT 1 FROM asset ia WHERE ia.id = " + t + ".asset_id AND " + sectorReach("ia.sector_code") + ")";
    }

    static final Table ORGANISATION = new Table("organisation", "organisation", "id", "TRUE",
            "jsonb_build_object('id', t.id, 'code', t.code, 'name', t.name, 'settings', t.settings, 'version', t.version)");
    static final Table ASSET = new Table("asset", "asset", "organisation_id",
            assetLive("t"), "to_jsonb(t)" + CLEAN);
    static final Table MEDIA = new Table("media", "media", "organisation_id",
            "((t.target_type = 'asset' AND EXISTS (SELECT 1 FROM asset a WHERE a.id = t.target_id AND " + assetLive("a") + ")) "
                    + "OR (t.target_type = 'asset_event' AND EXISTS (SELECT 1 FROM asset_event e JOIN asset a ON a.id = e.asset_id "
                    + "WHERE e.id = t.target_id AND " + assetLive("a") + ")))",
            // the stored object's key stays on the server: files download through the media endpoints
            "to_jsonb(t)" + CLEAN + " - 'storage_key'");
    static final Table MOVEMENT = new Table("movement", "movement", "organisation_id",
            movementLive("t"), "to_jsonb(t)" + CLEAN);
    static final Table MOVEMENT_ITEM = new Table("movement_item", "movement_item", "organisation_id", itemLive("t"),
            "to_jsonb(t)" + CLEAN);

    /** In the order a device best applies them (parents first); the feed itself is in change order. */
    static final List<Table> TABLES = List.of(
            ORGANISATION,
            new Table("asset_code_setting", "asset_code_setting", "organisation_id", "TRUE", "to_jsonb(t)" + CLEAN),
            new Table("organisation_sector", "organisation_sector", "organisation_id", sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("code_pattern", "code_pattern", "organisation_id",
                    "(t.sector_code IS NULL OR " + sectorReach("t.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            new Table("evidence_rule", "evidence_rule", "organisation_id",
                    "(t.sector_code IS NULL OR " + sectorReach("t.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            new Table("branch", "branch", "organisation_id", branchReach("t.id"), "to_jsonb(t)" + CLEAN),
            new Table("location", "location", "organisation_id", branchReach("t.branch_id"), "to_jsonb(t)" + CLEAN),
            new Table("asset_category", "asset_category", "organisation_id", sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("field_definition", "field_definition", "organisation_id", sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("category_field", "category_field", "organisation_id",
                    "EXISTS (SELECT 1 FROM asset_category c WHERE c.id = t.category_id AND c.deleted_at IS NULL AND "
                            + sectorReach("c.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            ASSET,
            MEDIA,
            new Table("stocktake", "stocktake", "organisation_id",
                    "t.status = 'COUNTING' AND " + branchReach("t.branch_id"), "to_jsonb(t)" + CLEAN),
            MOVEMENT,
            MOVEMENT_ITEM);

    private SyncFeed() {
    }

    static Table table(String entity) {
        return TABLES.stream().filter(t -> t.entity().equals(entity)).findFirst().orElse(null);
    }

    /** The rows of one table changed after the cursor, by transactions all finished, oldest first. */
    static String changes(Table t) {
        return "SELECT x.id, x.change_txid, x.change_seq, x.version, x.live, CASE WHEN x.live THEN CAST(x.data AS text) END AS data "
                + "FROM (SELECT t.id, t.change_txid, t.change_seq, t.version, (t.deleted_at IS NULL AND " + t.live() + ") AS live, "
                + t.data() + " AS data FROM " + t.table() + " t WHERE t." + t.orgColumn() + " = :org "
                + "AND (t.change_txid, t.change_seq) > (:tx, :seq) AND t.change_txid < :xmin "
                + "ORDER BY t.change_txid, t.change_seq LIMIT :n) x";
    }

    /** Hard-deleted rows after the cursor. */
    static final String TOMBSTONES = """
            SELECT entity, entity_id AS id, change_txid, change_seq FROM sync_tombstone
            WHERE organisation_id = :org AND (change_txid, change_seq) > (:tx, :seq) AND change_txid < :xmin
            ORDER BY change_txid, change_seq LIMIT :n""";

    /** What the device holds of this table that it may no longer see (a lost branch or sector). */
    static String stale(Table t) {
        return "SELECT k.entity_id FROM device_sync_item k WHERE k.device_id = :device AND k.entity = '" + t.entity() + "' "
                + "AND NOT EXISTS (SELECT 1 FROM " + t.table() + " t WHERE t.id = k.entity_id AND t." + t.orgColumn() + " = :org "
                + "AND t.deleted_at IS NULL AND " + t.live() + ") LIMIT :n";
    }

    /** The files of these assets (on the asset or one of its events) the device may see, for an asset it newly holds. */
    static final String MEDIA_OF_ASSETS = "SELECT t.id, t.version, CAST(" + MEDIA.data() + " AS text) AS data FROM media t "
            + "WHERE t.organisation_id = :org AND t.deleted_at IS NULL AND t.target_id IS NOT NULL AND (t.target_id IN (:parents) "
            + "OR t.target_id IN (SELECT e.id FROM asset_event e WHERE e.asset_id IN (:parents))) AND " + MEDIA.live();

    /** The items of these movements, for a movement the device newly holds. */
    static final String ITEMS_OF_MOVEMENTS = "SELECT t.id, t.version, CAST(" + MOVEMENT_ITEM.data() + " AS text) AS data "
            + "FROM movement_item t WHERE t.organisation_id = :org AND t.deleted_at IS NULL AND t.movement_id IN (:parents) AND "
            + itemLive("t");

    /** What the device holds of the fields of these categories, to drop with them. */
    static final String HELD_FIELDS_OF_CATEGORIES = """
            SELECT k.entity_id FROM device_sync_item k JOIN category_field t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'category_field' AND t.category_id IN (:parents)""";

    /** What the device holds of the files of these assets, to drop with them. */
    static final String HELD_MEDIA_OF_ASSETS = """
            SELECT k.entity_id FROM device_sync_item k JOIN media t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'media'
              AND (t.target_id IN (:parents) OR t.target_id IN (SELECT e.id FROM asset_event e WHERE e.asset_id IN (:parents)))""";

    /** What the device holds of the items of these movements, to drop with them. */
    static final String HELD_ITEMS_OF_MOVEMENTS = """
            SELECT k.entity_id FROM device_sync_item k JOIN movement_item t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'movement_item' AND t.movement_id IN (:parents)""";
}
