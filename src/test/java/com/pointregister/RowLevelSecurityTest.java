package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The database-level cross-tenant suite: connected as asset_app with organisation A set, no tenant table returns a
 * row of organisation B, and a row for B cannot be written. Without any organisation set, nothing is visible.
 */
class RowLevelSecurityTest {
    private static final List<String> TENANT_TABLES = List.of("organisation", "branch", "membership",
            "membership_branch", "membership_sector", "invitation", "verification_document", "support_grant", "audit_log",
            "idempotency_key", "org_counter", "organisation_sector", "asset_category", "field_definition", "category_field", "location",
            "asset", "asset_event", "asset_code_setting", "code_pattern", "code_counter", "asset_code_alias", "media",
            "import_job", "import_row_error", "saved_view",
            "evidence_rule", "approval_rule", "approval", "custody_assignment", "damage_report", "asset_exit",
            "third_party", "movement_route_setting", "movement", "movement_item", "movement_step",
            "stocktake", "stocktake_scope", "stocktake_variance", "stocktake_scan",
            "inventory_snapshot_run", "inventory_snapshot", "data_export",
            "organisation_transfer_settings", "asset_lineage",
            "sync_tombstone", "device", "device_code_block", "device_sync_item", "sync_action", "sync_conflict");

    private static String url;
    private static final UUID ORG_A = UUID.randomUUID();
    private static final UUID ORG_B = UUID.randomUUID();
    private static final UUID USER_A = UUID.randomUUID();
    private static final UUID USER_B = UUID.randomUUID();
    private static final UUID BRANCH_B = UUID.randomUUID();

    @BeforeAll
    static void seed() throws SQLException {
        url = TestDatabases.createMigrated("asset_rls");
        // seeded as the owner-superuser, which row-level security does not restrict
        try (Connection c = TestDatabases.connectAsOwner(url); Statement s = c.createStatement()) {
            for (Object[] o : new Object[][]{{ORG_A, "ORG-AAAAAA", USER_A, "a@example.test"}, {ORG_B, "ORG-BBBBBB", USER_B, "b@example.test"}}) {
                s.execute("INSERT INTO app_user (id, email) VALUES ('" + o[2] + "', '" + o[3] + "')");
                s.execute("INSERT INTO organisation (id, code, name, region_code) VALUES ('" + o[0] + "', '" + o[1] + "', 'Org', 'GA')");
            }
            for (Object[] b : new Object[][]{{UUID.randomUUID(), ORG_A, USER_A}, {BRANCH_B, ORG_B, USER_B}}) {
                s.execute("INSERT INTO branch (id, organisation_id, label, path, depth, name, type) VALUES ('"
                        + b[0] + "', '" + b[1] + "', 'b1', 'b1', 1, 'Head office', 'HEAD_OFFICE')");
                s.execute("INSERT INTO membership (id, organisation_id, user_id, role_code, home_branch_id) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + b[2] + "', 'OWNER', '" + b[0] + "')");
                s.execute("INSERT INTO audit_log (id, organisation_id, actor_type, action) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', 'SYSTEM', 'TEST')");
                s.execute("INSERT INTO org_counter (id, organisation_id, name, value) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', 'branch_label', 1)");
                // a sector with one category, one field and the link between them
                UUID category = UUID.randomUUID();
                UUID field = UUID.randomUUID();
                s.execute("INSERT INTO organisation_sector (id, organisation_id, sector_code, template_id, status) SELECT '"
                        + UUID.randomUUID() + "', '" + b[1] + "', 'EDUCATION', id, 'TRIAL' FROM sector_template "
                        + "WHERE sector_code = 'EDUCATION' AND is_current");
                s.execute("INSERT INTO asset_category (id, organisation_id, sector_code, label, path, depth, code, name) VALUES ('"
                        + category + "', '" + b[1] + "', 'EDUCATION', 'c1', 'c1', 1, 'FURNITURE', 'Furniture')");
                s.execute("INSERT INTO field_definition (id, organisation_id, sector_code, field_key, label, field_type) VALUES ('"
                        + field + "', '" + b[1] + "', 'EDUCATION', 'brand', 'Brand', 'TEXT')");
                s.execute("INSERT INTO category_field (id, organisation_id, category_id, field_id) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + category + "', '" + field + "')");
                // the member limited to the Education sector
                s.execute("INSERT INTO membership_sector (id, organisation_id, membership_id, sector_code) SELECT '" + UUID.randomUUID()
                        + "', '" + b[1] + "', id, 'EDUCATION' FROM membership WHERE organisation_id = '" + b[1] + "'");
                // a rule: a photo of every new asset
                s.execute("INSERT INTO evidence_rule (id, organisation_id, event_type, media_kind) VALUES ('" + UUID.randomUUID()
                        + "', '" + b[1] + "', 'REGISTERED', 'PHOTO')");
                // an approval rule for exits, and one pending step of a request
                UUID approvalRule = UUID.randomUUID();
                s.execute("INSERT INTO approval_rule (id, organisation_id, subject_type) VALUES ('" + approvalRule + "', '" + b[1]
                        + "', 'EXIT')");
                s.execute("INSERT INTO approval (id, organisation_id, subject_type, subject_id, rule_id, level, requested_by_membership_id) "
                        + "SELECT '" + UUID.randomUUID() + "', '" + b[1] + "', 'EXIT', '" + UUID.randomUUID() + "', '" + approvalRule
                        + "', 1, id FROM membership WHERE organisation_id = '" + b[1] + "' LIMIT 1");
                // a site under the Head office
                s.execute("INSERT INTO location (id, organisation_id, branch_id, label, path, depth, type, name) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + b[0] + "', 'l1', 'l1', 1, 'SITE', 'Main site')");
                // an asset of that category in the Head office, with its first ledger event
                UUID asset = UUID.randomUUID();
                s.execute("INSERT INTO asset (id, organisation_id, sector_code, category_id, branch_id, name) VALUES ('"
                        + asset + "', '" + b[1] + "', 'EDUCATION', '" + category + "', '" + b[0] + "', 'Desk')");
                s.execute("INSERT INTO asset_event (id, organisation_id, asset_id, seq, event_type, actor_type) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + asset + "', 1, 'REGISTERED', 'SYSTEM')");
                // assigned to the owner, and a damage report
                s.execute("INSERT INTO custody_assignment (id, organisation_id, asset_id, membership_id, kind, out_at, out_event_id) "
                        + "SELECT '" + UUID.randomUUID() + "', '" + b[1] + "', '" + asset + "', id, 'ASSIGNMENT', now(), '"
                        + UUID.randomUUID() + "' FROM membership WHERE organisation_id = '" + b[1] + "' LIMIT 1");
                s.execute("INSERT INTO damage_report (id, organisation_id, asset_id, event_id, occurred_on, cause, severity, description) "
                        + "VALUES ('" + UUID.randomUUID() + "', '" + b[1] + "', '" + asset + "', '" + UUID.randomUUID()
                        + "', current_date, 'ACCIDENT', 'MINOR', 'Scratched top')");
                // its transfer settings, and the asset's lineage
                s.execute("INSERT INTO organisation_transfer_settings (id, organisation_id) VALUES ('" + UUID.randomUUID() + "', '"
                        + b[1] + "')");
                s.execute("INSERT INTO asset_lineage (id, organisation_id, lineage_id, asset_id, sequence) VALUES ('" + UUID.randomUUID()
                        + "', '" + b[1] + "', '" + UUID.randomUUID() + "', '" + asset + "', 1)");
                // a pending exit of it
                s.execute("INSERT INTO asset_exit (id, organisation_id, number, asset_id, exit_type, reason, exit_date, "
                        + "requested_by_membership_id, request_event_id) SELECT '" + UUID.randomUUID() + "', '" + b[1]
                        + "', 'EX-2026-00001', '" + asset + "', 'SCRAPPED', 'Broken', current_date, id, '" + UUID.randomUUID()
                        + "' FROM membership WHERE organisation_id = '" + b[1] + "' LIMIT 1");
                // a stock-take of the Head office counting the site, with the asset's line and a scan
                UUID stocktake = UUID.randomUUID();
                s.execute("INSERT INTO stocktake (id, organisation_id, number, name, branch_id, status) VALUES ('" + stocktake + "', '"
                        + b[1] + "', 'ST-2026-00001', 'Year end', '" + b[0] + "', 'COUNTING')");
                s.execute("INSERT INTO stocktake_scope (id, organisation_id, stocktake_id, branch_id, location_id) SELECT '"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + stocktake + "', '" + b[0] + "', id FROM location WHERE organisation_id = '"
                        + b[1] + "' LIMIT 1");
                s.execute("INSERT INTO stocktake_variance (id, organisation_id, stocktake_id, asset_id, expected) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + stocktake + "', '" + asset + "', true)");
                s.execute("INSERT INTO stocktake_scan (id, organisation_id, stocktake_id, client_id, method, asset_id, outcome, scanned_at) "
                        + "VALUES ('" + UUID.randomUUID() + "', '" + b[1] + "', '" + stocktake + "', 'c1', 'TICK', '" + asset + "', 'FOUND', now())");
                // its code, the code settings, a pattern and a counter
                s.execute("INSERT INTO asset_code_alias (id, organisation_id, asset_id, code, scope_key, kind) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + asset + "', 'DESK-00001', 'ORG', 'CURRENT')");
                s.execute("INSERT INTO asset_code_setting (id, organisation_id) VALUES ('" + UUID.randomUUID() + "', '" + b[1] + "')");
                s.execute("INSERT INTO code_pattern (id, organisation_id, pattern) VALUES ('" + UUID.randomUUID() + "', '"
                        + b[1] + "', '{CAT}-{SEQ:5}')");
                s.execute("INSERT INTO code_counter (id, organisation_id, counter_key, value) VALUES ('" + UUID.randomUUID()
                        + "', '" + b[1] + "', 'ORG|DESK-{5}', 1)");
                // a photo of the asset
                s.execute("INSERT INTO media (id, organisation_id, kind, content_type, size_bytes, sha256, storage_key, uploaded_by, "
                        + "target_type, target_id, attached_at) VALUES ('" + UUID.randomUUID() + "', '" + b[1] + "', 'PHOTO', 'image/png', 16, '"
                        + "0".repeat(64) + "', 'org/" + b[1] + "/media/" + UUID.randomUUID() + ".png', '" + b[2] + "', 'asset', '"
                        + asset + "', now())");
                // the Owner's saved view
                s.execute("INSERT INTO saved_view (id, organisation_id, owner_membership_id, name) SELECT '" + UUID.randomUUID()
                        + "', '" + b[1] + "', id, 'My desks' FROM membership WHERE organisation_id = '" + b[1] + "'");
                // a repairer, the default days in transit, and the desk on its way to the repairer
                UUID party = UUID.randomUUID();
                s.execute("INSERT INTO third_party (id, organisation_id, name, type) VALUES ('" + party + "', '" + b[1]
                        + "', 'Kofi Repairs', 'VENDOR_REPAIRER')");
                s.execute("INSERT INTO movement_route_setting (id, organisation_id, expected_days) VALUES ('" + UUID.randomUUID()
                        + "', '" + b[1] + "', 3)");
                UUID movement = UUID.randomUUID();
                s.execute("INSERT INTO movement (id, organisation_id, number, type, status, from_branch_id, third_party_id, purpose) VALUES ('"
                        + movement + "', '" + b[1] + "', 'MV-2026-00001', 'THIRD_PARTY', 'REQUESTED', '" + b[0] + "', '" + party
                        + "', 'REPAIR')");
                s.execute("INSERT INTO movement_item (id, organisation_id, movement_id, asset_id, prior_status) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + movement + "', '" + asset + "', 'IN_USE')");
                s.execute("INSERT INTO movement_step (id, organisation_id, movement_id, step) VALUES ('" + UUID.randomUUID()
                        + "', '" + b[1] + "', '" + movement + "', 'REQUESTED')");
                // October's inventory snapshot, holding the desk
                UUID run = UUID.randomUUID();
                s.execute("INSERT INTO inventory_snapshot_run (id, organisation_id, period, taken_at, assets) VALUES ('" + run + "', '"
                        + b[1] + "', '2026-10-31', '2026-11-01T00:05:00Z', 1)");
                s.execute("INSERT INTO inventory_snapshot (id, organisation_id, run_id, asset_id, branch_id, status, sector_code, category_id) "
                        + "VALUES ('" + UUID.randomUUID() + "', '" + b[1] + "', '" + run + "', '" + asset + "', '" + b[0] + "', 'IN_USE', "
                        + "'EDUCATION', '" + category + "')");
                // a finished data export
                s.execute("INSERT INTO data_export (id, organisation_id, status, storage_key) VALUES ('" + UUID.randomUUID() + "', '"
                        + b[1] + "', 'DONE', 'org/" + b[1] + "/exports/x.zip')");
                // an import with one problem in its report
                UUID job = UUID.randomUUID();
                s.execute("INSERT INTO import_job (id, organisation_id, sector_code, file_key, status) VALUES ('" + job + "', '"
                        + b[1] + "', 'EDUCATION', 'org/" + b[1] + "/imports/x.xlsx', 'INVALID')");
                s.execute("INSERT INTO import_row_error (id, organisation_id, import_job_id, row_number, message) VALUES ('"
                        + UUID.randomUUID() + "', '" + b[1] + "', '" + job + "', 3, 'Name is required')");
            }
        }
    }

    @Test
    void organisationACannotReadAnyRowOfOrganisationB() throws SQLException {
        try (Connection c = TestDatabases.connectAsApp(url)) {
            c.setAutoCommit(false);
            bind(c, ORG_A, USER_A);
            for (String table : TENANT_TABLES) {
                String column = table.equals("organisation") ? "id" : "organisation_id";
                assertEquals(0, count(c, "SELECT count(*) FROM " + table + " WHERE " + column + " = '" + ORG_B + "'"),
                        table + " leaks organisation B's rows");
            }
            assertEquals(1, count(c, "SELECT count(*) FROM branch"), "A sees its own branch");
            c.rollback();
        }
    }

    @Test
    void organisationACannotWriteRowsForOrganisationB() throws SQLException {
        try (Connection c = TestDatabases.connectAsApp(url)) {
            c.setAutoCommit(false);
            bind(c, ORG_A, USER_A);
            SQLException insert = assertThrows(SQLException.class, () -> exec(c,
                    "INSERT INTO branch (id, organisation_id, label, path, depth, name, type) VALUES ('"
                            + UUID.randomUUID() + "', '" + ORG_B + "', 'b9', 'b9', 1, 'Intruder', 'BRANCH')"));
            assertTrue(insert.getMessage().contains("row-level security"), insert.getMessage());
            c.rollback();

            bind(c, ORG_A, USER_A);
            assertEquals(0, update(c, "UPDATE branch SET name = 'Changed' WHERE id = '" + BRANCH_B + "'"));
            assertEquals(0, update(c, "DELETE FROM branch WHERE id = '" + BRANCH_B + "'"));
            c.rollback();
        }
    }

    @Test
    void withoutATenantNothingIsVisible() throws SQLException {
        try (Connection c = TestDatabases.connectAsApp(url)) {
            c.setAutoCommit(false);
            for (String table : TENANT_TABLES) {
                assertEquals(0, count(c, "SELECT count(*) FROM " + table), table + " is visible without a tenant");
            }
            // a setting used earlier on the connection reads as '' afterwards: still nothing, and no cast error
            bind(c, ORG_A, USER_A);
            c.commit();
            assertEquals(0, count(c, "SELECT count(*) FROM branch"));
            c.rollback();
        }
    }

    @Test
    void auditLogIsAppendOnlyForTheApp() throws SQLException {
        try (Connection c = TestDatabases.connectAsApp(url)) {
            c.setAutoCommit(false);
            bind(c, ORG_A, USER_A);
            assertThrows(SQLException.class, () -> exec(c, "UPDATE audit_log SET action = 'X'"));
            c.rollback();
            bind(c, ORG_A, USER_A);
            assertThrows(SQLException.class, () -> exec(c, "DELETE FROM audit_log"));
            c.rollback();
        }
    }

    @Test
    void aUserSeesTheirOwnMembershipsInOtherOrganisationsOnly() throws SQLException {
        try (Connection c = TestDatabases.connectAsApp(url)) {
            c.setAutoCommit(false);
            bind(c, null, USER_B);
            assertEquals(1, count(c, "SELECT count(*) FROM membership"));
            assertEquals(1, count(c, "SELECT count(*) FROM organisation"), "the switcher lists B's own organisation");
            assertEquals(0, count(c, "SELECT count(*) FROM branch"));
            c.rollback();
        }
    }

    private static void bind(Connection c, UUID org, UUID user) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT set_config('app.current_org', ?, true), set_config('app.current_user', ?, true)")) {
            ps.setString(1, org == null ? "" : org.toString());
            ps.setString(2, user == null ? "" : user.toString());
            ps.execute();
        }
    }

    private static long count(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private static int update(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            return st.executeUpdate(sql);
        }
    }
}
