-- Rights of the runtime roles. The roles themselves are created once per server by a superuser
-- (scripts/db/create-roles.sql); each grant here is skipped when its role does not exist, so a developer database
-- run as a single user still migrates.
--
--   asset_owner     runs Flyway, owns the schema (the role running this migration)
--   asset_app       the running API: DML on tables, INSERT and SELECT only on audit_log; not the owner and no
--                   BYPASSRLS, so row-level security always applies
--   asset_platform  platform admin features: organisation status and verification columns only
--   asset_readonly  backups and reporting checks: SELECT; created WITH BYPASSRLS (create-roles.sql) so pg_dump
--                   sees every row
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT USAGE ON SCHEMA public TO asset_app;
        GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO asset_app;
        REVOKE ALL ON flyway_schema_history FROM asset_app;
        -- reference data is read only for the app; platform staff live outside its reach
        REVOKE INSERT, UPDATE, DELETE ON region, role, permission, role_permission FROM asset_app;
        REVOKE ALL ON platform_admin FROM asset_app;
        REVOKE UPDATE, DELETE, TRUNCATE ON audit_log FROM asset_app;
        GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO asset_app;
        GRANT EXECUTE ON FUNCTION app_current_org(), app_current_user() TO asset_app;
        -- tables added by later migrations get the same rights
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO asset_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO asset_app;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_platform') THEN
        GRANT USAGE ON SCHEMA public TO asset_platform;
        GRANT SELECT ON region, role, permission, role_permission TO asset_platform;
        GRANT SELECT, INSERT, UPDATE ON platform_admin TO asset_platform;
        GRANT SELECT (id, code, name, region_code, city, verification_status, status, created_at, version)
            ON organisation TO asset_platform;
        GRANT UPDATE (verification_status, status, updated_at, updated_by, version) ON organisation TO asset_platform;
        GRANT SELECT, UPDATE (reviewed_by, decision, note, updated_at, updated_by, version)
            ON verification_document TO asset_platform;
        -- the org_switcher policy on organisation reads membership with the caller's rights; membership's own
        -- policies still show the platform no rows
        GRANT SELECT (organisation_id, user_id) ON membership TO asset_platform;
        -- the platform reads organisations and their verification documents, never other tenant data
        EXECUTE 'CREATE POLICY platform_organisations ON organisation TO asset_platform USING (true) WITH CHECK (true)';
        EXECUTE 'CREATE POLICY platform_verification ON verification_document TO asset_platform USING (true) WITH CHECK (true)';
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_readonly') THEN
        GRANT USAGE ON SCHEMA public TO asset_readonly;
        GRANT SELECT ON ALL TABLES IN SCHEMA public TO asset_readonly;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO asset_readonly;
    END IF;
END
$$;
