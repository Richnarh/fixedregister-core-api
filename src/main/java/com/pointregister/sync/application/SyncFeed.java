package com.pointregister.sync.application;

import java.util.List;

/**
 * The syncable tables, as SQL: what of each a device may see ({@code live}, a condition on the row {@code t}) and what
 * it receives of it ({@code data}). The scope parameters are {@code :allBranches} / {@code :paths} (the member's
 * branches and those below them) and {@code :sectors} (the sectors the member reaches that are active).
 * <p>
 * Raw SQL by necessity: one generic reader over seventeen tables of eight modules, with ltree reach. Nothing here
 * writes those tables.
 */
final class SyncFeed {
    /** One syncable table. {@code orgFilter}: the condition that keeps the row to the organisation ({@code :org}). */
    record Table(String entity, String table, String orgFilter, String live, String data) {
    }

    private static final String OWN = "t.organisation_id = :org";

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

    // ---- transfers between organisations: two-sided, each side sees its own part

    /**
     * A transfer the device sees: accepted or in transit, and for the sender, from a branch in reach with an asset of a
     * sector it sees; for the receiver, to a branch in reach with an item mapped to a category of a sector it sees.
     */
    static String transferLive(String tr) {
        return tr + ".deleted_at IS NULL AND " + tr + ".status IN ('ACCEPTED', 'IN_TRANSIT') AND (("
                + tr + ".sender_org_id = :org AND " + branchReach(tr + ".sender_branch_id")
                + " AND EXISTS (SELECT 1 FROM org_transfer_item ti JOIN asset ta ON ta.id = ti.source_asset_id WHERE ti.transfer_id = "
                + tr + ".id AND ti.deleted_at IS NULL AND " + sectorReach("ta.sector_code") + ")) OR ("
                + tr + ".receiver_org_id = :org AND " + tr + ".receiver_branch_id IS NOT NULL AND " + branchReach(tr + ".receiver_branch_id")
                + " AND EXISTS (SELECT 1 FROM org_transfer_item ti JOIN asset_category tc ON tc.id = ti.target_category_id WHERE "
                + "ti.transfer_id = " + tr + ".id AND ti.deleted_at IS NULL AND " + sectorReach("tc.sector_code") + ")))";
    }

    /** An item of a transfer the device sees: the sender's asset, or the receiver's mapped category, of a sector it sees. */
    static String transferItemLive(String t) {
        return "EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = " + t + ".transfer_id AND " + transferLive("tr") + " AND ("
                + "(tr.sender_org_id = :org AND EXISTS (SELECT 1 FROM asset ia WHERE ia.id = " + t + ".source_asset_id AND "
                + sectorReach("ia.sector_code") + ")) OR (tr.receiver_org_id = :org AND EXISTS (SELECT 1 FROM asset_category ic "
                + "WHERE ic.id = " + t + ".target_category_id AND " + sectorReach("ic.sector_code") + "))))";
    }

    /** The transfer as each side sees it: the other organisation by its name and code, and its own branch only. */
    static final String TRANSFER_DATA = """
            CASE WHEN t.sender_org_id = :org THEN jsonb_build_object('id', t.id, 'number', t.number, 'side', 'SENDER',
                'status', t.status, 'reason', t.reason, 'handoverMode', t.handover_mode, 'counterpartName', t.receiver_org_name,
                'counterpartCode', t.receiver_org_code, 'branchId', t.sender_branch_id, 'movementId', t.movement_id,
                'sentAt', t.sent_at, 'acceptedAt', t.accepted_at, 'version', t.version)
            ELSE jsonb_build_object('id', t.id, 'number', t.number, 'side', 'RECEIVER', 'status', t.status, 'reason', t.reason,
                'handoverMode', t.handover_mode, 'counterpartName', t.sender_org_name, 'counterpartCode', t.sender_org_code,
                'branchId', t.receiver_branch_id, 'sentAt', t.sent_at, 'acceptedAt', t.accepted_at, 'version', t.version) END""";

    /**
     * An item as each side sees it: the sender its own asset; the receiver the shared snapshot and its own mapping, never
     * the sender's asset id.
     */
    static final String TRANSFER_ITEM_DATA = """
            CASE WHEN (SELECT tr.sender_org_id FROM org_transfer tr WHERE tr.id = t.transfer_id) = :org
            THEN jsonb_build_object('id', t.id, 'transferId', t.transfer_id, 'side', 'SENDER', 'assetId', t.source_asset_id,
                'status', t.status, 'conditionDispatch', t.condition_dispatch, 'conditionReceipt', t.condition_receipt,
                'version', t.version)
            ELSE jsonb_build_object('id', t.id, 'transferId', t.transfer_id, 'side', 'RECEIVER', 'snapshot', t.snapshot,
                'status', t.status, 'conditionDispatch', t.condition_dispatch, 'conditionReceipt', t.condition_receipt,
                'categoryId', t.target_category_id, 'branchId', t.target_branch_id, 'locationId', t.target_location_id,
                'code', t.target_code, 'assetId', t.target_asset_id, 'version', t.version) END""";

    static final String TRANSFER_OWN = "(t.sender_org_id = :org OR t.receiver_org_id = :org)";
    static final String TRANSFER_ITEM_OWN = "t.transfer_id IN (SELECT tro.id FROM org_transfer tro "
            + "WHERE tro.sender_org_id = :org OR tro.receiver_org_id = :org)";

    static final Table ORG_TRANSFER = new Table("org_transfer", "org_transfer", TRANSFER_OWN, transferLive("t"), TRANSFER_DATA);
    static final Table ORG_TRANSFER_ITEM = new Table("org_transfer_item", "org_transfer_item", TRANSFER_ITEM_OWN,
            transferItemLive("t"), TRANSFER_ITEM_DATA);

    static final Table ORGANISATION = new Table("organisation", "organisation", "t.id = :org", "TRUE",
            "jsonb_build_object('id', t.id, 'code', t.code, 'name', t.name, 'settings', t.settings, 'version', t.version)");
    static final Table ASSET = new Table("asset", "asset", OWN,
            assetLive("t"), "to_jsonb(t)" + CLEAN);
    static final Table MEDIA = new Table("media", "media", OWN,
            "((t.target_type = 'asset' AND EXISTS (SELECT 1 FROM asset a WHERE a.id = t.target_id AND " + assetLive("a") + ")) "
                    + "OR (t.target_type = 'asset_event' AND EXISTS (SELECT 1 FROM asset_event e JOIN asset a ON a.id = e.asset_id "
                    + "WHERE e.id = t.target_id AND " + assetLive("a") + ")) "
                    + "OR (t.target_type = 'movement' AND EXISTS (SELECT 1 FROM movement mm WHERE mm.id = t.target_id AND "
                    + movementLive("mm") + ")))",
            // the stored object's key stays on the server: files download through the media endpoints
            "to_jsonb(t)" + CLEAN + " - 'storage_key'");
    static final Table MOVEMENT = new Table("movement", "movement", OWN,
            movementLive("t"), "to_jsonb(t)" + CLEAN);
    static final Table MOVEMENT_ITEM = new Table("movement_item", "movement_item", OWN, itemLive("t"),
            "to_jsonb(t)" + CLEAN);

    /** In the order a device best applies them (parents first); the feed itself is in change order. */
    static final List<Table> TABLES = List.of(
            ORGANISATION,
            new Table("asset_code_setting", "asset_code_setting", OWN, "TRUE", "to_jsonb(t)" + CLEAN),
            new Table("organisation_sector", "organisation_sector", OWN, sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("code_pattern", "code_pattern", OWN,
                    "(t.sector_code IS NULL OR " + sectorReach("t.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            new Table("evidence_rule", "evidence_rule", OWN,
                    "(t.sector_code IS NULL OR " + sectorReach("t.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            new Table("branch", "branch", OWN, branchReach("t.id"), "to_jsonb(t)" + CLEAN),
            new Table("location", "location", OWN, branchReach("t.branch_id"), "to_jsonb(t)" + CLEAN),
            new Table("asset_category", "asset_category", OWN, sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("field_definition", "field_definition", OWN, sectorReach("t.sector_code"), "to_jsonb(t)" + CLEAN),
            new Table("category_field", "category_field", OWN,
                    "EXISTS (SELECT 1 FROM asset_category c WHERE c.id = t.category_id AND c.deleted_at IS NULL AND "
                            + sectorReach("c.sector_code") + ")", "to_jsonb(t)" + CLEAN),
            ASSET,
            MEDIA,
            new Table("stocktake", "stocktake", OWN,
                    "t.status = 'COUNTING' AND " + branchReach("t.branch_id"), "to_jsonb(t)" + CLEAN),
            MOVEMENT,
            MOVEMENT_ITEM,
            ORG_TRANSFER,
            ORG_TRANSFER_ITEM);

    private SyncFeed() {
    }

    static Table table(String entity) {
        return TABLES.stream().filter(t -> t.entity().equals(entity)).findFirst().orElse(null);
    }

    /** The rows of one table changed after the cursor, by transactions all finished, oldest first. */
    static String changes(Table t) {
        return "SELECT x.id, x.change_txid, x.change_seq, x.version, x.live, CASE WHEN x.live THEN CAST(x.data AS text) END AS data "
                + "FROM (SELECT t.id, t.change_txid, t.change_seq, t.version, (t.deleted_at IS NULL AND " + t.live() + ") AS live, "
                + t.data() + " AS data FROM " + t.table() + " t WHERE " + t.orgFilter() + " "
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
                + "AND NOT EXISTS (SELECT 1 FROM " + t.table() + " t WHERE t.id = k.entity_id AND " + t.orgFilter() + " "
                + "AND t.deleted_at IS NULL AND " + t.live() + ") LIMIT :n";
    }

    /** The files of these assets (on the asset or one of its events) the device may see, for an asset it newly holds. */
    static final String MEDIA_OF_ASSETS = "SELECT t.id, t.version, CAST(" + MEDIA.data() + " AS text) AS data FROM media t "
            + "WHERE t.organisation_id = :org AND t.deleted_at IS NULL AND ((t.target_type = 'asset' AND t.target_id IN (:parents)) "
            + "OR (t.target_type = 'asset_event' AND t.target_id IN (SELECT e.id FROM asset_event e WHERE e.asset_id IN (:parents)))) AND "
            + MEDIA.live();

    /** The files of these movements, for a movement the device newly holds. */
    static final String MEDIA_OF_MOVEMENTS = "SELECT t.id, t.version, CAST(" + MEDIA.data() + " AS text) AS data FROM media t "
            + "WHERE t.organisation_id = :org AND t.deleted_at IS NULL AND t.target_type = 'movement' AND t.target_id IN (:parents) "
            + "AND " + MEDIA.live();

    /** The items of these transfers, for a transfer the device newly holds. */
    static final String ITEMS_OF_TRANSFERS = "SELECT t.id, t.version, CAST(" + TRANSFER_ITEM_DATA + " AS text) AS data "
            + "FROM org_transfer_item t WHERE t.deleted_at IS NULL AND t.transfer_id IN (:parents) AND " + transferItemLive("t");

    /** What the device holds of the items of these transfers, to drop with them. */
    static final String HELD_ITEMS_OF_TRANSFERS = """
            SELECT k.entity_id FROM device_sync_item k JOIN org_transfer_item t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'org_transfer_item' AND t.transfer_id IN (:parents)""";

    /** What the device holds of the files of these movements, to drop with them. */
    static final String HELD_MEDIA_OF_MOVEMENTS = """
            SELECT k.entity_id FROM device_sync_item k JOIN media t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'media' AND t.target_type = 'movement' AND t.target_id IN (:parents)""";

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
              AND ((t.target_type = 'asset' AND t.target_id IN (:parents))
                OR (t.target_type = 'asset_event' AND t.target_id IN (SELECT e.id FROM asset_event e WHERE e.asset_id IN (:parents))))""";

    /** What the device holds of the items of these movements, to drop with them. */
    static final String HELD_ITEMS_OF_MOVEMENTS = """
            SELECT k.entity_id FROM device_sync_item k JOIN movement_item t ON t.id = k.entity_id
            WHERE k.device_id = :device AND k.entity = 'movement_item' AND t.movement_id IN (:parents)""";
}
