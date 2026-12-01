-- Phase 6: service contracts' expiry reminders (60, 30 and 7 days before the end date, each once; a renewal - a new
-- end date - re-arms them). The alert job runs with no signed-in person: this function tells it only which
-- organisations have a running contract ending within 60 days; it then binds each one and reads under row-level
-- security (the V34 pattern; the owner reads through a read-only policy of its own where the app has its own role).

ALTER TABLE service_contract ADD COLUMN expiry_reminded_days integer CHECK (expiry_reminded_days IN (60, 30, 7));

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY reminder_scan ON service_contract FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION maintenance_orgs_with_contracts_ending(today date) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM service_contract
WHERE active AND deleted_at IS NULL AND end_date >= today AND end_date <= today + 60
$$;
REVOKE ALL ON FUNCTION maintenance_orgs_with_contracts_ending(date) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION maintenance_orgs_with_contracts_ending(date) TO asset_app;
    END IF;
END
$$;
