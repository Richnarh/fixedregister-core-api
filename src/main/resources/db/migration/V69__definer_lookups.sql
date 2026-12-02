-- The SECURITY DEFINER lookups (a public token's organisation, the organisations a nightly job has work in, the
-- directory of organisations for transfers, a delivery receipt's notification) run as the schema owner, before any
-- organisation is bound. FORCE ROW LEVEL SECURITY applies the tenant policies to the owner too, and asset_owner is
-- neither a superuser nor BYPASSRLS (scripts/db/create-roles.sql), so those lookups found nothing outside the tests
-- (which migrated as the superuser): a tenant link or a public fault link answered 404, and the nightly jobs saw no
-- organisation.
--
-- Each table such a lookup reads gets a second, read-only policy for the owning role (the role running this
-- migration, which owns the functions). asset_app and asset_platform are not that role: for them only the tenant
-- policies apply, as before. A new SECURITY DEFINER lookup on another table adds that table here, in a new migration.
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['asset_public_token', 'custody_assignment', 'delivery', 'fleet_driver', 'inventory_snapshot_run',
                             'maintenance_plan', 'movement', 'notification', 'org_transfer', 'org_transfer_file', 'org_transfer_item',
                             'organisation', 'organisation_transfer_settings', 're_document', 're_lease', 'service_contract',
                             'sync_tombstone', 'work_order']
    LOOP
        IF EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                   WHERE n.nspname = 'public' AND c.relname = t AND c.relkind = 'r' AND c.relrowsecurity) THEN
            EXECUTE format('CREATE POLICY definer_lookup ON %I FOR SELECT TO CURRENT_USER USING (true)', t);
        END IF;
    END LOOP;
END
$$;
