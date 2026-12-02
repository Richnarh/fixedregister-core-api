-- Phase 9, the foundation of the sector packs.
--
-- A sector's templates now come from files in the repository (templates/<sector>/v<n>.yaml), checked by a validator
-- and loaded into the catalogue by the repeatable Java migration R__Sector_templates, under this role. A published
-- version is never changed: a change is the next version, which organisations are offered as an upgrade.
--
-- A sector is released to pilots first (only the organisations on its pilot list may enable it), then to everyone.
-- Its template names the sector's features (FUEL_LOG, MAP, ...): an organisation has a feature while one of its
-- sectors in use lists it.

ALTER TABLE sector
    ADD COLUMN release  text NOT NULL DEFAULT 'LIVE' CHECK (release IN ('PILOT', 'LIVE')),
    ADD COLUMN features text[] NOT NULL DEFAULT '{}';

-- the file's hash (a published version that changes on disk stops the loader), and what the template brings beyond
-- categories and fields: {codePattern, evidenceRules[], maintenancePlans[], reports[]}
ALTER TABLE sector_template
    ADD COLUMN content_hash text,
    ADD COLUMN extras       jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(extras) = 'object');

-- a template date field the organisation's reminders follow from the start (insurance, licence, certificate expiry)
ALTER TABLE template_field ADD COLUMN tracked boolean NOT NULL DEFAULT false;
ALTER TABLE template_field ADD CONSTRAINT ck_template_field_tracked CHECK (NOT tracked OR field_type = 'DATE');

-- the template version the organisation chose not to take (the offer comes back with the next one)
ALTER TABLE organisation_sector ADD COLUMN skipped_version integer CHECK (skipped_version >= 1);

-- the organisations piloting a sector before its release: set by the platform console
CREATE TABLE sector_pilot (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    sector_code     text NOT NULL REFERENCES sector (code),
    note            text CHECK (note IS NULL OR length(note) <= 300),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_sector_pilot UNIQUE (organisation_id, sector_code)
);

ALTER TABLE sector_pilot ENABLE ROW LEVEL SECURITY;
ALTER TABLE sector_pilot FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sector_pilot USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        -- the organisation sees whether it pilots a sector; only the platform console changes the list
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON sector_pilot FROM asset_app;
        GRANT SELECT ON sector_pilot TO asset_app;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_platform') THEN
        GRANT SELECT (code, name, release, sort_order, is_active, deleted_at) ON sector TO asset_platform;
        GRANT SELECT (sector_code, template_version, is_current, published_at) ON sector_template TO asset_platform;
        GRANT SELECT, INSERT, DELETE ON sector_pilot TO asset_platform;
        EXECUTE 'CREATE POLICY platform_sector_pilots ON sector_pilot TO asset_platform USING (true) WITH CHECK (true)';
    END IF;
END
$$;
