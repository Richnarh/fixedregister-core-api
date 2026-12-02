package com.pointregister.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

/**
 * One real PostgreSQL 16 server per test JVM (the zonky embedded-postgres library, no Docker), with isolated
 * databases inside it.
 * <p>
 * Migrations run as {@code asset_owner}, which owns each database and its schema and, as create-roles.sql makes it,
 * is neither a superuser nor BYPASSRLS (so the SECURITY DEFINER lookups meet the forced tenant policies as they do in
 * production); the application and the row-level-security tests connect as {@code asset_app}, which is not the owner
 * and has no BYPASSRLS, so the policies are always in force. The superuser only creates the roles, the databases and
 * the extensions, and seeds test rows ({@link #exec}).
 */
public final class TestDatabases {
    public static final String OWNER_USER = "asset_owner";
    public static final String OWNER_PASSWORD = "asset_owner_test";
    public static final String APP_USER = "asset_app";
    public static final String APP_PASSWORD = "asset_app_test";
    public static final String PLATFORM_USER = "asset_platform";
    public static final String PLATFORM_PASSWORD = "asset_platform_test";
    /** The backup role (pg_dump): read only, BYPASSRLS, as create-roles.sql makes it. */
    public static final String READONLY_USER = "asset_readonly";
    public static final String READONLY_PASSWORD = "asset_readonly_test";

    private static EmbeddedPostgres postgres;

    private TestDatabases() {
    }

    public static synchronized EmbeddedPostgres server() {
        if (postgres == null) {
            try {
                postgres = EmbeddedPostgres.builder()
                        .setPGStartupWait(Duration.ofSeconds(90))
                        .setServerConfig("max_connections", "300")
                        .start();
                exec(postgres.getJdbcUrl("postgres", "postgres"), "DO $$ BEGIN "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + OWNER_USER + "') THEN "
                        + "CREATE ROLE " + OWNER_USER + " LOGIN PASSWORD '" + OWNER_PASSWORD + "' NOSUPERUSER NOBYPASSRLS; "
                        + "END IF; "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + APP_USER + "') THEN "
                        + "CREATE ROLE " + APP_USER + " LOGIN PASSWORD '" + APP_PASSWORD + "' NOSUPERUSER NOBYPASSRLS; "
                        + "END IF; "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + PLATFORM_USER + "') THEN "
                        + "CREATE ROLE " + PLATFORM_USER + " LOGIN PASSWORD '" + PLATFORM_PASSWORD + "' NOSUPERUSER NOBYPASSRLS; "
                        + "END IF; "
                        + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + READONLY_USER + "') THEN "
                        + "CREATE ROLE " + READONLY_USER + " LOGIN PASSWORD '" + READONLY_PASSWORD + "' NOSUPERUSER BYPASSRLS; "
                        + "END IF; END $$");
            } catch (IOException e) {
                throw new UncheckedIOException("Could not start embedded PostgreSQL", e);
            }
        }
        return postgres;
    }

    /** A fresh database with every migration applied; returns its JDBC URL. */
    public static String createMigrated(String name) {
        String url = create(name);
        Flyway.configure().dataSource(url, OWNER_USER, OWNER_PASSWORD).locations("classpath:db/migration").load().migrate();
        return url;
    }

    public static String create(String name) {
        EmbeddedPostgres pg = server();
        exec(pg.getJdbcUrl("postgres", "postgres"), "DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
        exec(pg.getJdbcUrl("postgres", "postgres"), "CREATE DATABASE " + name + " OWNER " + OWNER_USER);
        // without zonky's "?user=postgres": a user in the URL wins over the one passed to the driver
        String url = "jdbc:postgresql://localhost:" + pg.getPort() + "/" + name;
        // as create-roles.sql: the owner owns the schema; extensions need the superuser (the migration's IF NOT EXISTS skips them)
        exec(url, "ALTER SCHEMA public OWNER TO " + OWNER_USER + "; CREATE EXTENSION IF NOT EXISTS citext; "
                + "CREATE EXTENSION IF NOT EXISTS ltree; CREATE EXTENSION IF NOT EXISTS pgcrypto");
        return url;
    }

    public static Connection connectAsApp(String url) throws SQLException {
        return DriverManager.getConnection(url, APP_USER, APP_PASSWORD);
    }

    public static Connection connectAsReadonly(String url) throws SQLException {
        return DriverManager.getConnection(url, READONLY_USER, READONLY_PASSWORD);
    }

    public static Connection connectAsOwner(String url) throws SQLException {
        return DriverManager.getConnection(url, "postgres", "postgres");
    }

    public static void exec(String jdbcUrl, String sql) {
        try (Connection c = DriverManager.getConnection(jdbcUrl, "postgres", "postgres");
             Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("SQL failed: " + e.getMessage(), e);
        }
    }
}
