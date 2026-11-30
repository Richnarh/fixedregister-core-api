-- Overdue check-out reminders: a check-out past its due date is announced once, by email, to the member holding the
-- asset and to the members who manage custody at its branch. overdue_alerted_at says it was sent.
--
-- The job runs with no signed-in person, so as for movements (V34) a function owned by the migration role tells it
-- only which organisations have a check-out to announce; it returns ids and nothing else. The job then binds each
-- organisation and reads its check-outs under row-level security like any request.

ALTER TABLE custody_assignment ADD COLUMN overdue_alerted_at timestamptz;

DO $$
BEGIN
    -- only where the app has a role of its own (see V34)
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY overdue_scan ON custody_assignment FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION custody_orgs_with_overdue(at timestamptz) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM custody_assignment
WHERE kind = 'CHECKOUT' AND returned_at IS NULL AND deleted_at IS NULL AND due_at < at AND overdue_alerted_at IS NULL
$$;
REVOKE ALL ON FUNCTION custody_orgs_with_overdue(timestamptz) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION custody_orgs_with_overdue(timestamptz) TO asset_app;
    END IF;
END
$$;
