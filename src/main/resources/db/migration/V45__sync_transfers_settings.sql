-- Phase 4 part B, finishing: open transfers in the sync feed, the asset's sync-review flag, tombstones that work and
-- are cleaned up, and the platform's own settings (the oldest mobile app version still supported).

-- Transfers between organisations sync like the other tables (two-sided: each side's device sees its own part). They
-- are never hard-deleted, so they need no tombstone trigger.
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['org_transfer', 'org_transfer_item']
    LOOP
        EXECUTE format('ALTER TABLE %I ADD COLUMN change_seq bigint NOT NULL DEFAULT nextval(''sync_change_seq'')', t);
        EXECUTE format('ALTER TABLE %I ADD COLUMN change_txid bigint NOT NULL DEFAULT txid_current()', t);
        EXECUTE format('CREATE TRIGGER sync_mark_change BEFORE INSERT OR UPDATE ON %I FOR EACH ROW EXECUTE FUNCTION sync_mark_change()', t);
    END LOOP;
END
$$;
-- each organisation reads only its own side's rows, in feed order; items through their transfers
CREATE INDEX ix_org_transfer_sync_sender ON org_transfer (sender_org_id, change_txid, change_seq);
CREATE INDEX ix_org_transfer_sync_receiver ON org_transfer (receiver_org_id, change_txid, change_seq);

-- An offline edit clashed with the server: the asset waits for its conflicts to be settled.
ALTER TABLE asset ADD COLUMN sync_review boolean NOT NULL DEFAULT false;
CREATE INDEX ix_asset_sync_review ON asset (organisation_id) WHERE sync_review;

-- Tombstones are written by a SECURITY DEFINER trigger: as the owner, row-level security (FORCE) still applies, so a
-- hard delete outside a tenant transaction would fail its check. The trigger takes the organisation from the deleted
-- row itself, so the owner may insert any. The clean-up job asks which organisations have old tombstones (ids only),
-- as the overdue jobs do (V34, V38), then deletes them with each organisation bound.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY tombstone_write ON sync_tombstone FOR INSERT TO %I WITH CHECK (true)', current_user);
        EXECUTE format('CREATE POLICY tombstone_scan ON sync_tombstone FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION sync_orgs_with_old_tombstones(before timestamptz) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM sync_tombstone WHERE created_at < before
$$;
REVOKE ALL ON FUNCTION sync_orgs_with_old_tombstones(timestamptz) FROM PUBLIC;

-- The platform's own settings, set in the platform console. Not a tenant table: one value for every organisation.
CREATE TABLE platform_setting (
    key        text PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9_.]{1,79}$'),
    value      text NOT NULL CHECK (length(value) <= 400),
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by text
);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION sync_orgs_with_old_tombstones(timestamptz) TO asset_app;
        -- the API reads the settings; only the platform console changes them
        REVOKE INSERT, UPDATE, DELETE ON platform_setting FROM asset_app;
        GRANT SELECT ON platform_setting TO asset_app;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_platform') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON platform_setting TO asset_platform;
    END IF;
END
$$;
