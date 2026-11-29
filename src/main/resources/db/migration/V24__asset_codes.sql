-- Phase 2: asset codes.
--
-- asset_code_alias is the code registry: one row per code an asset has had, as CURRENT (its code now), ALIAS (a code
-- it had; scans still find it) or RETIRED (the code of a disposed asset). A code is unique within its scope, of every
-- kind, so a retired or replaced code is never handed out again. The scope is the organisation's setting
-- (asset_code_setting): the whole organisation (scope_key 'ORG'), one sector ('S:<sector>') or one branch
-- ('B:<branch id>'), and it can change only while no codes exist. asset.code keeps the current code for lists and
-- search.
--
-- code_pattern says how codes are generated, per sector or for all (sector_code NULL). code_counter holds the
-- counters, one per scope and rendered prefix, taken with a row-locked upsert so two assets never get one number.

CREATE TABLE asset_code_setting (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL UNIQUE REFERENCES organisation (id),
    scope           text NOT NULL DEFAULT 'ORGANISATION' CHECK (scope IN ('ORGANISATION', 'SECTOR', 'BRANCH')),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);

CREATE TABLE code_pattern (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- NULL: the organisation's pattern for every sector without its own
    sector_code     text,
    pattern         text NOT NULL CHECK (length(pattern) BETWEEN 1 AND 100),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_code_pattern_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code)
);
CREATE UNIQUE INDEX uq_code_pattern ON code_pattern (organisation_id, COALESCE(sector_code, ''));

CREATE TABLE code_counter (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    counter_key     text NOT NULL,
    value           bigint NOT NULL CHECK (value >= 0),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_code_counter UNIQUE (organisation_id, counter_key)
);

CREATE TABLE asset_code_alias (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    code            text NOT NULL CHECK (code ~ '^[A-Z0-9][A-Z0-9\-_/.]{0,59}$'),
    scope_key       text NOT NULL,
    kind            text NOT NULL CHECK (kind IN ('CURRENT', 'ALIAS', 'RETIRED')),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_asset_code_alias UNIQUE (organisation_id, scope_key, code),
    CONSTRAINT fk_asset_code_alias_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
-- one current code per asset
CREATE UNIQUE INDEX uq_asset_code_current ON asset_code_alias (asset_id) WHERE kind = 'CURRENT';
CREATE INDEX ix_asset_code_alias_code ON asset_code_alias (organisation_id, code);

-- uniqueness now lives in the registry, per scope
DROP INDEX uq_asset_code;

-- codes typed before this migration: into the code alphabet (anything else becomes -, a leading separator is
-- dropped), in capitals, and registered as current, organisation-wide. Two old codes that become the same stop the
-- migration with a unique violation rather than lose one (there are none before the first pilot).
UPDATE asset SET code = NULLIF(regexp_replace(regexp_replace(upper(trim(code)), '[^A-Z0-9\-_/.]', '-', 'g'),
                                              '^[^A-Z0-9]+', ''), '')
WHERE code IS NOT NULL;
UPDATE asset SET code = left(code, 60) WHERE code IS NOT NULL;
INSERT INTO asset_code_alias (id, organisation_id, asset_id, code, scope_key, kind, created_at, created_by)
SELECT gen_random_uuid(), organisation_id, id, code, 'ORG', 'CURRENT', now(), 'system'
FROM asset WHERE code IS NOT NULL AND deleted_at IS NULL;

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['asset_code_setting', 'code_pattern', 'code_counter', 'asset_code_alias']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- a code, once registered, is never deleted: replaced codes become aliases, a disposed asset's code is retired
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE DELETE, TRUNCATE ON asset_code_alias FROM asset_app;
    END IF;
END
$$;
