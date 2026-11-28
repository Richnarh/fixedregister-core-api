-- Sliding-window rate-limit counters shared by every API instance (sign-in, sign-up, emailed codes).
-- A bucket is a string such as signin:<sha256 of ip|email>; nothing personal is stored in clear.
-- Global table (no row-level security): rows hold no tenant data.
CREATE TABLE rate_limit_hit (
    id         bigserial PRIMARY KEY,
    bucket     text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_rate_limit_hit_bucket ON rate_limit_hit (bucket, created_at DESC);
CREATE INDEX ix_rate_limit_hit_created ON rate_limit_hit (created_at);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT SELECT, INSERT, DELETE ON rate_limit_hit TO asset_app;
        GRANT USAGE, SELECT ON SEQUENCE rate_limit_hit_id_seq TO asset_app;
    END IF;
END
$$;
