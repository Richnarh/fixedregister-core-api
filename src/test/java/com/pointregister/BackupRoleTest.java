package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec: a nightly pg_dump, copied off-site (deploy/backup/asset-db-backup.sh runs it as asset_readonly). The test
 * database has no pg_dump binary, so this reads what pg_dump reads, the way it reads it: row_security off (pg_dump
 * fails rather than dump a filtered table), every table and every sequence's value.
 */
class BackupRoleTest {
    private static String url;

    @BeforeAll
    static void migrate() {
        url = TestDatabases.createMigrated("asset_backup_role");
        // rows of two organisations, so a dump that saw only one tenant would show
        TestDatabases.exec(url, "INSERT INTO organisation (id, name, code, region_code) VALUES "
                + "('01900000-0000-7000-8000-00000000000a', 'Backup A', 'ORG-BKAAAA', 'GA'), "
                + "('01900000-0000-7000-8000-00000000000b', 'Backup B', 'ORG-BKBBBB', 'GA')");
        TestDatabases.exec(url, "INSERT INTO rate_limit_hit (bucket) VALUES ('backup-test')");
    }

    @Test
    void theBackupRoleReadsEveryTableAndSequenceWithRowSecurityOff() throws SQLException {
        try (Connection c = TestDatabases.connectAsReadonly(url); Statement s = c.createStatement()) {
            s.execute("SET row_security = off");
            List<String> tables = names(s, "SELECT quote_ident(relname) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                    + "WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') ORDER BY 1");
            List<String> sequences = names(s, "SELECT quote_ident(relname) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                    + "WHERE n.nspname = 'public' AND c.relkind = 'S' ORDER BY 1");
            assertThat(tables).contains("organisation", "audit_log", "flyway_schema_history");
            assertThat(sequences).contains("rate_limit_hit_id_seq");

            for (String table : tables) {
                s.executeQuery("SELECT * FROM " + table + " LIMIT 1").close();
            }
            for (String sequence : sequences) {
                try (ResultSet rs = s.executeQuery("SELECT last_value, is_called FROM " + sequence)) {
                    assertThat(rs.next()).as(sequence).isTrue();
                }
            }
            try (ResultSet rs = s.executeQuery("SELECT count(*) FROM organisation WHERE code IN ('ORG-BKAAAA', 'ORG-BKBBBB')")) {
                rs.next();
                assertThat(rs.getInt(1)).as("every organisation's rows, not one tenant's").isEqualTo(2);
            }
        }
    }

    @Test
    void theBackupRoleCannotWrite() throws SQLException {
        try (Connection c = TestDatabases.connectAsReadonly(url); Statement s = c.createStatement()) {
            assertThatThrownBy(() -> s.execute("INSERT INTO rate_limit_hit (bucket) VALUES ('x')"))
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> s.execute("UPDATE organisation SET name = 'x'"))
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> s.execute("SELECT nextval('rate_limit_hit_id_seq')"))
                    .hasMessageContaining("permission denied");
        }
    }

    private static List<String> names(Statement s, String sql) throws SQLException {
        List<String> out = new ArrayList<>();
        try (ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) out.add(rs.getString(1));
        }
        return out;
    }
}
