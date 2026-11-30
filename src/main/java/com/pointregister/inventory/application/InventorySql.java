package com.pointregister.inventory.application;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The SQL of the inventory: the organisation's assets as they are now, or as they were at a past moment rebuilt from
 * the asset ledger, as one subquery {@code inv} with the same columns either way:
 * {@code id, branch_id, location_id, custodian_membership_id, status, current_condition, sector_code, category_id,
 * cost, currency}. Disposed assets are left out (they have left the inventory); assets in transit or with a third
 * party stay in.
 * <p>
 * The rebuild: every event records what it changed as {@code {"field": [old, new]}}, under {@code changes} (ledger
 * steps) or at the top of an {@code UPDATED} event (the asset form). A field's value at moment T is the old value of
 * its first change after T, or the asset's value now when it has not changed since. An asset counts from its
 * registration ({@code created_at}). Pure: every value is a parameter.
 */
final class InventorySql {

    /** The ledger's field names ({@code AssetService.snapshot}) and the inventory's columns, in order. */
    static final Map<String, String> FIELDS;
    /** The SQL type of each rebuilt column (the ledger stores text). */
    private static final Map<String, String> TYPES;

    static {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("branchId", "branch_id");
        f.put("locationId", "location_id");
        f.put("custodianMembershipId", "custodian_membership_id");
        f.put("status", "status");
        f.put("currentCondition", "current_condition");
        f.put("sectorCode", "sector_code");
        f.put("categoryId", "category_id");
        f.put("acquisitionCost", "acquisition_cost");
        f.put("currency", "currency");
        FIELDS = Collections.unmodifiableMap(f);
        TYPES = Map.of("branch_id", "uuid", "location_id", "uuid", "custodian_membership_id", "uuid", "category_id", "uuid",
                "acquisition_cost", "numeric");
    }

    /** Who sees what: null lists mean everything; an empty list matches nothing. */
    record Reach(List<UUID> branches, List<String> sectors) {
        static Reach everything() {
            return new Reach(null, null);
        }
    }

    record Query(String sql, Map<String, Object> params) {
    }

    /** The {@code inv} subquery and the reach conditions that follow a {@code WHERE true}. */
    record From(String sql, String reach) {
    }

    private InventorySql() {
    }

    /**
     * {@code (SELECT ...) inv}: the inventory now ({@code at} null) or at that moment, and the conditions that keep it
     * within reach. Parameters go into {@code p}.
     */
    static From source(UUID organisationId, OffsetDateTime at, Reach reach, Map<String, Object> p) {
        p.put("org", organisationId);
        StringBuilder sql = new StringBuilder();
        if (at == null) {
            sql.append("(SELECT a.id, a.branch_id, a.location_id, a.custodian_membership_id, a.status, a.current_condition,"
                    + " a.sector_code, a.category_id, a.acquisition_cost AS cost, a.currency FROM asset a"
                    + " WHERE a.organisation_id = :org AND a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')) inv");
        } else {
            p.put("at", at);
            sql.append("(SELECT * FROM (SELECT a.id");
            for (Map.Entry<String, String> f : FIELDS.entrySet()) {
                String col = f.getValue();
                String old = "x." + col + "_ch->>0";
                String typed = TYPES.containsKey(col) ? "CAST(" + old + " AS " + TYPES.get(col) + ")" : old;
                sql.append(", CASE WHEN x.").append(col).append("_ch IS NULL THEN a.").append(col)
                        .append(" ELSE ").append(typed).append(" END AS ").append(col.equals("acquisition_cost") ? "cost" : col);
            }
            sql.append(" FROM asset a LEFT JOIN LATERAL (SELECT");
            boolean first = true;
            for (Map.Entry<String, String> f : FIELDS.entrySet()) {
                sql.append(first ? " " : ", ");
                first = false;
                sql.append("(array_agg(c.ch->'").append(f.getKey()).append("' ORDER BY e.seq) FILTER (WHERE jsonb_exists(c.ch, '")
                        .append(f.getKey()).append("')))[1] AS ").append(f.getValue()).append("_ch");
            }
            sql.append(" FROM asset_event e CROSS JOIN LATERAL (SELECT COALESCE(e.data->'changes',"
                    + " CASE WHEN e.event_type = 'UPDATED' THEN e.data END) AS ch) c"
                    + " WHERE e.organisation_id = a.organisation_id AND e.asset_id = a.id AND e.occurred_at > :at) x ON true"
                    + " WHERE a.organisation_id = :org AND a.created_at <= :at AND (a.deleted_at IS NULL OR a.deleted_at > :at))"
                    + " rebuilt WHERE rebuilt.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')) inv");
        }
        StringBuilder where = new StringBuilder();
        if (reach.branches() != null) {
            where.append(" AND inv.branch_id IN (:reach)");
            p.put("reach", reach.branches().isEmpty() ? List.of(new UUID(0, 0)) : reach.branches());
        }
        if (reach.sectors() != null) {
            where.append(" AND inv.sector_code IN (:sectors)");
            p.put("sectors", reach.sectors().isEmpty() ? List.of("") : reach.sectors());
        }
        return new From(sql.toString(), where.toString());
    }

    /** What the caller narrows to: a branch subtree, one branch exactly, a sector, a category subtree, statuses. */
    record Narrow(String branchPath, UUID branchId, String sector, String categoryPath, List<String> statuses) {
        static Narrow none() {
            return new Narrow(null, null, null, null, null);
        }
    }

    static String narrow(Narrow n, Map<String, Object> p) {
        StringBuilder sql = new StringBuilder();
        if (n.branchPath() != null) {
            sql.append(" AND inv.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org"
                    + " AND b.path <@ CAST(:branchPath AS ltree))");
            p.put("branchPath", n.branchPath());
        }
        if (n.branchId() != null) {
            sql.append(" AND inv.branch_id = :branchId");
            p.put("branchId", n.branchId());
        }
        if (n.sector() != null) {
            sql.append(" AND inv.sector_code = :sector");
            p.put("sector", n.sector());
        }
        if (n.categoryPath() != null) {
            sql.append(" AND inv.category_id IN (SELECT c.id FROM asset_category c WHERE c.organisation_id = :org"
                    + " AND c.path <@ CAST(:categoryPath AS ltree))");
            p.put("categoryPath", n.categoryPath());
        }
        if (n.statuses() != null && !n.statuses().isEmpty()) {
            sql.append(" AND inv.status IN (:statuses)");
            p.put("statuses", n.statuses());
        }
        return sql.toString();
    }

    /**
     * Counts and cost per {@code groupColumn} (an inv column), status and currency: rows of
     * {@code (key, status, currency, assets, cost)}.
     */
    static Query grouped(UUID org, OffsetDateTime at, Reach reach, Narrow n, String groupColumn) {
        if (!FIELDS.containsValue(groupColumn) || groupColumn.equals("acquisition_cost") || groupColumn.equals("currency")) {
            throw new IllegalArgumentException("Not a grouping column: " + groupColumn);
        }
        Map<String, Object> p = new LinkedHashMap<>();
        From from = source(org, at, reach, p);
        String sql = "SELECT inv." + groupColumn + " AS key, inv.status, inv.currency, count(*) AS assets, sum(inv.cost) AS cost FROM "
                + from.sql() + " WHERE true" + from.reach() + narrow(n, p) + " GROUP BY inv." + groupColumn + ", inv.status, inv.currency";
        return new Query(sql, p);
    }

    /** The assets themselves, for the drill-down list, ordered by code then name. */
    static Query assets(UUID org, OffsetDateTime at, Reach reach, Narrow n, UUID locationId, boolean noLocation,
                        UUID custodian, boolean noCustodian) {
        Map<String, Object> p = new LinkedHashMap<>();
        From from = source(org, at, reach, p);
        StringBuilder sql = new StringBuilder("SELECT inv.*, a.code, a.name, a.tag_code, a.acquisition_date FROM ").append(from.sql())
                .append(" JOIN asset a ON a.organisation_id = :org AND a.id = inv.id WHERE true").append(from.reach())
                .append(narrow(n, p));
        if (locationId != null) {
            sql.append(" AND inv.location_id IN (SELECT l.id FROM location l WHERE l.organisation_id = :org AND l.path <@"
                    + " (SELECT l2.path FROM location l2 WHERE l2.organisation_id = :org AND l2.id = :location))");
            p.put("location", locationId);
        }
        if (noLocation) sql.append(" AND inv.location_id IS NULL");
        if (custodian != null) {
            sql.append(" AND inv.custodian_membership_id = :custodian");
            p.put("custodian", custodian);
        }
        if (noCustodian) sql.append(" AND inv.custodian_membership_id IS NULL");
        sql.append(" ORDER BY a.code NULLS LAST, a.name, inv.id");
        return new Query(sql.toString(), p);
    }

    /**
     * The month's snapshot taken now, in one statement (one view of the data): the run with its totals, then its rows,
     * every asset of the organisation (no reach: the snapshot is the organisation's). When the period already has a run
     * (another instance took it), nothing is written.
     */
    static Query takeSnapshot(UUID org, UUID runId, java.time.LocalDate period, OffsetDateTime takenAt) {
        Map<String, Object> p = new LinkedHashMap<>();
        String from = source(org, null, Reach.everything(), p).sql();
        p.put("run", runId);
        p.put("period", period);
        // the app's clock, as the ledger's events use it (not the database's now(), the transaction's start)
        p.put("takenAt", takenAt);
        return new Query("WITH snap AS (SELECT inv.* FROM " + from + "),"
                + " run AS (INSERT INTO inventory_snapshot_run (id, organisation_id, period, taken_at, assets, created_at,"
                + " created_by) SELECT :run, :org, :period, :takenAt, count(*), now(), 'system' FROM snap"
                + " ON CONFLICT (organisation_id, period) DO NOTHING RETURNING id)"
                + " INSERT INTO inventory_snapshot (id, organisation_id, run_id, asset_id, branch_id, location_id,"
                + " custodian_membership_id, status, current_condition, sector_code, category_id, cost, currency, created_at, created_by)"
                + " SELECT gen_random_uuid(), :org, run.id, snap.id, snap.branch_id, snap.location_id, snap.custodian_membership_id,"
                + " snap.status, snap.current_condition, snap.sector_code, snap.category_id, snap.cost, snap.currency, now(), 'system'"
                + " FROM snap CROSS JOIN run", p);
    }

    /**
     * The differences between a stored snapshot and the rebuild at the month's end ({@code at}): rows of
     * {@code (asset_id, in_snapshot, in_rebuild, fields, changed_after)} where anything differs, at most {@code limit}.
     * {@code changed_after}: the asset was changed between the month's end and a few seconds after the snapshot was
     * taken, which explains the difference (the snapshot is taken shortly after the month ends, and a change being saved
     * while it is taken may land on either side).
     */
    static Query compare(UUID org, UUID runId, OffsetDateTime at, OffsetDateTime takenAt, int limit) {
        Map<String, Object> p = new LinkedHashMap<>();
        String from = source(org, at, Reach.everything(), p).sql();
        p.put("run", runId);
        p.put("takenAt", takenAt);
        StringBuilder diff = new StringBuilder("array_remove(ARRAY[");
        String[] cols = {"branch_id", "location_id", "custodian_membership_id", "status", "current_condition", "sector_code",
                "category_id", "cost", "currency"};
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) diff.append(", ");
            diff.append("CASE WHEN s.").append(cols[i]).append(" IS DISTINCT FROM inv.").append(cols[i]).append(" THEN '")
                    .append(cols[i]).append("' END");
        }
        diff.append("], NULL)");
        String sql = "SELECT COALESCE(s.asset_id, inv.id) AS asset_id, s.asset_id IS NOT NULL AS in_snapshot,"
                + " inv.id IS NOT NULL AS in_rebuild, " + diff + " AS fields,"
                + " EXISTS (SELECT 1 FROM asset_event ce WHERE ce.organisation_id = :org AND ce.asset_id = COALESCE(s.asset_id, inv.id)"
                + " AND ce.occurred_at > :at AND ce.occurred_at <= CAST(:takenAt AS timestamptz) + interval '5 seconds') AS changed_after"
                + " FROM (SELECT * FROM inventory_snapshot WHERE organisation_id = :org AND run_id = :run) s"
                + " FULL OUTER JOIN " + from + " ON inv.id = s.asset_id"
                + " WHERE s.asset_id IS NULL OR inv.id IS NULL OR cardinality(" + diff + ") > 0"
                + " ORDER BY 1 LIMIT " + Math.max(1, limit);
        return new Query(sql, p);
    }
}
