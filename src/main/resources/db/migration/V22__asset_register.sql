-- Phase 2: the asset register and its append-only event ledger.
--
-- An asset belongs to one of the organisation's sectors and a category of that sector, sits in a branch and
-- optionally a location of that same branch, and may have a custodian (a member). The common columns are here; the
-- category's own fields are in attributes (jsonb), checked against the field definitions by the API (FieldRules).
-- Every reference is an (organisation_id, ...) pair, so it can never point into another organisation; the
-- location's carries the branch too, so an asset is never placed in another branch's room.
--
-- asset_event is the ledger: one row per change, numbered per asset, written in the same transaction as the asset
-- row. asset_app may insert and read it, never change it.

-- lets asset reference a category of its own sector
ALTER TABLE asset_category ADD CONSTRAINT uq_asset_category_org_sector_id UNIQUE (organisation_id, sector_code, id);

CREATE TABLE asset (
    id                      uuid PRIMARY KEY,
    organisation_id         uuid NOT NULL REFERENCES organisation (id),
    sector_code             text NOT NULL,
    category_id             uuid NOT NULL,
    branch_id               uuid NOT NULL,
    location_id             uuid,
    custodian_membership_id uuid,
    -- typed for now; generated codes, uniqueness scopes, aliases and retired codes come with the asset-code work
    code                    text CHECK (code IS NULL OR length(code) BETWEEN 1 AND 60),
    -- the code of a tag fixed to the asset (a barcode or RFID tag bought pre-printed), when it is not the asset code
    tag_code                text CHECK (tag_code IS NULL OR length(tag_code) BETWEEN 1 AND 60),
    name                    text NOT NULL CHECK (length(name) BETWEEN 1 AND 200),
    description             text,
    status                  text NOT NULL DEFAULT 'IN_USE'
                                CHECK (status IN ('IN_USE', 'IN_STORE', 'UNDER_REPAIR', 'MISSING', 'DISPOSED')),
    acquired_condition      text CHECK (acquired_condition IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    current_condition       text CHECK (current_condition IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    acquisition_date        date,
    acquisition_cost        numeric(14, 2) CHECK (acquisition_cost >= 0),
    currency                text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    supplier                text,
    invoice_number          text,
    attributes              jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(attributes) = 'object'),
    version                 bigint NOT NULL DEFAULT 0,
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              text,
    updated_at              timestamptz,
    updated_by              text,
    deleted_at              timestamptz,
    CONSTRAINT uq_asset_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_asset_category FOREIGN KEY (organisation_id, sector_code, category_id)
        REFERENCES asset_category (organisation_id, sector_code, id),
    CONSTRAINT fk_asset_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_asset_location FOREIGN KEY (organisation_id, branch_id, location_id)
        REFERENCES location (organisation_id, branch_id, id),
    CONSTRAINT fk_asset_custodian FOREIGN KEY (organisation_id, custodian_membership_id)
        REFERENCES membership (organisation_id, id)
);
CREATE UNIQUE INDEX uq_asset_code ON asset (organisation_id, lower(code)) WHERE code IS NOT NULL AND deleted_at IS NULL;
CREATE UNIQUE INDEX uq_asset_tag_code ON asset (organisation_id, lower(tag_code)) WHERE tag_code IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX ix_asset_branch ON asset (organisation_id, branch_id);
CREATE INDEX ix_asset_category ON asset (organisation_id, category_id);
CREATE INDEX ix_asset_location ON asset (organisation_id, location_id) WHERE location_id IS NOT NULL;

CREATE TABLE asset_event (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    -- 1, 2, 3 ... per asset: the order of its history, and a second writer of the same number fails
    seq             integer NOT NULL CHECK (seq >= 1),
    event_type      text NOT NULL CHECK (event_type IN ('REGISTERED', 'UPDATED')),
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    actor_type      text NOT NULL CHECK (actor_type IN ('USER', 'PLATFORM_ADMIN', 'SYSTEM')),
    actor_id        uuid,
    actor_email     text,
    -- REGISTERED: the asset as registered; UPDATED: {"field": [old, new], ...}
    data            jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(data) = 'object'),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_asset_event_seq UNIQUE (asset_id, seq),
    CONSTRAINT fk_asset_event_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['asset', 'asset_event']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- the ledger is append-only for the app, like audit_log
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON asset_event FROM asset_app;
    END IF;
END
$$;
