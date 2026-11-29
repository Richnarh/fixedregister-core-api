-- Backups run pg_dump as asset_readonly (deploy/backup). pg_dump reads every sequence's value, and V7 granted that
-- role SELECT on tables only, so the dump stopped at rate_limit_hit_id_seq (V11). Sequences only: table rights stay
-- as V7 and later migrations set them.
DO
$$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_readonly') THEN
        GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO asset_readonly;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON SEQUENCES TO asset_readonly;
    END IF;
END
$$;
