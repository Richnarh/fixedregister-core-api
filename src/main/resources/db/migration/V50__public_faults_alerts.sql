-- Phase 6: the public QR fault page, and the service-level alerts of work orders. Whoever scans an asset's QR code reports a fault without signing in: the page has
-- no organisation bound, and row-level security hides every asset from it. This function, owned by the migration role,
-- answers only which organisation and asset an active token (its SHA-256) belongs to; the page then binds that
-- organisation and reads the asset's name and branch under row-level security like any request. As in V34, the owner
-- reads through a read-only policy of its own (only where the app has a role of its own); asset_app can only call it.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY token_scan ON asset_public_token FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION asset_public_token_find(hash text)
    RETURNS TABLE (organisation_id uuid, asset_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT t.organisation_id, t.asset_id FROM asset_public_token t
WHERE t.token_hash = hash AND t.active AND t.deleted_at IS NULL
$$;
REVOKE ALL ON FUNCTION asset_public_token_find(text) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION asset_public_token_find(text) TO asset_app;
    END IF;
END
$$;

-- ---- service-level alerts: each sent once per work order and target ("RESPONSE_SOON@<epoch>", ...)
ALTER TABLE work_order ADD COLUMN sla_alerts text[] NOT NULL DEFAULT '{}';

-- which organisations have open work (ids only), for the alert job; it binds each one and reads under row-level security
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY alert_scan ON work_order FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;
CREATE FUNCTION maintenance_orgs_with_open_work() RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM work_order
WHERE deleted_at IS NULL AND status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')
$$;
REVOKE ALL ON FUNCTION maintenance_orgs_with_open_work() FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION maintenance_orgs_with_open_work() TO asset_app;
    END IF;
END
$$;
