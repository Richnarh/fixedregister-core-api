-- Phase 2, first part: the sector framework.
--
-- Global catalogue (no row-level security, read only for the app): a sector (Education, General Business, ...) has
-- versioned templates; a template lists its categories (a tree, by code) and its fields. Enabling a sector for an
-- organisation (organisation_sector) copies the current template into the organisation's own category tree
-- (asset_category) and fields (field_definition, linked to categories by category_field), which the organisation can
-- then change without touching the catalogue.
--
-- A field linked to a category applies to that category and the categories below it; a field linked to no category
-- applies to every category of its sector.

CREATE TABLE sector (
    id            uuid PRIMARY KEY,
    code          text NOT NULL UNIQUE CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    name          text NOT NULL,
    description   text NOT NULL,
    -- the price shown at sign-up, per month; NULL until the business sets it (the screen then shows no price)
    monthly_price numeric(12, 2) CHECK (monthly_price >= 0),
    currency      text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    trial_days    integer NOT NULL DEFAULT 30 CHECK (trial_days BETWEEN 0 AND 365),
    sort_order    integer NOT NULL DEFAULT 0,
    is_active     boolean NOT NULL DEFAULT true,
    version       bigint NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    text,
    updated_at    timestamptz,
    updated_by    text,
    deleted_at    timestamptz
);

CREATE TABLE sector_template (
    id               uuid PRIMARY KEY,
    sector_code      text NOT NULL REFERENCES sector (code),
    template_version integer NOT NULL CHECK (template_version >= 1),
    is_current       boolean NOT NULL DEFAULT false,
    published_at     timestamptz NOT NULL DEFAULT now(),
    notes            text,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_sector_template UNIQUE (sector_code, template_version)
);
-- one current template per sector
CREATE UNIQUE INDEX uq_sector_template_current ON sector_template (sector_code) WHERE is_current;

CREATE TABLE template_category (
    id          uuid PRIMARY KEY,
    template_id uuid NOT NULL REFERENCES sector_template (id),
    code        text NOT NULL CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    parent_code text,
    name        text NOT NULL,
    sort_order  integer NOT NULL DEFAULT 0,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz,
    CONSTRAINT uq_template_category UNIQUE (template_id, code),
    CONSTRAINT fk_template_category_parent FOREIGN KEY (template_id, parent_code) REFERENCES template_category (template_id, code)
);

-- The field types and their settings, shared by template_field and field_definition:
--   TEXT, LONG_TEXT   validation {"maxLength": n, "pattern": "regex"}
--   INTEGER, DECIMAL  validation {"min": n, "max": n}; unit ("GB", "kW", ...)
--   BOOLEAN, DATE     validation {"min": "yyyy-mm-dd", "max": "yyyy-mm-dd"} for DATE
--   SELECT, MULTI_SELECT  options ["Wood", "Metal", ...] (required for these two, empty for the others)
CREATE TABLE template_field (
    id             uuid PRIMARY KEY,
    template_id    uuid NOT NULL REFERENCES sector_template (id),
    field_key      text NOT NULL CHECK (field_key ~ '^[a-z][a-z0-9_]{1,39}$'),
    label          text NOT NULL,
    field_type     text NOT NULL CHECK (field_type IN ('TEXT', 'LONG_TEXT', 'INTEGER', 'DECIMAL', 'BOOLEAN', 'DATE',
                                                        'SELECT', 'MULTI_SELECT')),
    required       boolean NOT NULL DEFAULT false,
    options        jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(options) = 'array'),
    unit           text,
    validation     jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(validation) = 'object'),
    help_text      text,
    -- the categories it applies to (codes of this template); empty: every category of the sector
    category_codes text[] NOT NULL DEFAULT '{}',
    sort_order     integer NOT NULL DEFAULT 0,
    version        bigint NOT NULL DEFAULT 0,
    created_at     timestamptz NOT NULL DEFAULT now(),
    created_by     text,
    updated_at     timestamptz,
    updated_by     text,
    deleted_at     timestamptz,
    CONSTRAINT uq_template_field UNIQUE (template_id, field_key),
    CONSTRAINT ck_template_field_options CHECK ((field_type IN ('SELECT', 'MULTI_SELECT')) = (jsonb_array_length(options) > 0))
);

-- Tenant tables.

CREATE TABLE organisation_sector (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    sector_code     text NOT NULL REFERENCES sector (code),
    template_id     uuid NOT NULL REFERENCES sector_template (id),
    plan            text NOT NULL DEFAULT 'STANDARD',
    status          text NOT NULL CHECK (status IN ('TRIAL', 'ACTIVE', 'SUSPENDED', 'CANCELLED')),
    trial_ends_at   timestamptz,
    enabled_at      timestamptz NOT NULL DEFAULT now(),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_organisation_sector UNIQUE (organisation_id, sector_code)
);

CREATE TABLE asset_category (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    sector_code     text NOT NULL,
    parent_id       uuid,
    -- short tree label from the organisation's counter: c1, c2 and so on
    label           text NOT NULL CHECK (label ~ '^c[0-9]+$'),
    path            ltree NOT NULL,
    depth           integer NOT NULL CHECK (depth BETWEEN 1 AND 4),
    code            text NOT NULL CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    name            text NOT NULL,
    -- the template category it was copied from; NULL for the organisation's own
    template_code   text,
    hidden          boolean NOT NULL DEFAULT false,
    sort_order      integer NOT NULL DEFAULT 0,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_asset_category_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_asset_category_code UNIQUE (organisation_id, sector_code, code),
    CONSTRAINT uq_asset_category_label UNIQUE (organisation_id, label),
    CONSTRAINT fk_asset_category_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code),
    CONSTRAINT fk_asset_category_parent FOREIGN KEY (organisation_id, parent_id) REFERENCES asset_category (organisation_id, id)
);
CREATE INDEX ix_asset_category_path ON asset_category USING gist (path);

CREATE TABLE field_definition (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    sector_code     text NOT NULL,
    field_key       text NOT NULL CHECK (field_key ~ '^[a-z][a-z0-9_]{1,39}$'),
    label           text NOT NULL,
    field_type      text NOT NULL CHECK (field_type IN ('TEXT', 'LONG_TEXT', 'INTEGER', 'DECIMAL', 'BOOLEAN', 'DATE',
                                                         'SELECT', 'MULTI_SELECT')),
    required        boolean NOT NULL DEFAULT false,
    options         jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(options) = 'array'),
    unit            text,
    validation      jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(validation) = 'object'),
    help_text       text,
    -- the template field it was copied from; NULL for a custom field
    template_key    text,
    hidden          boolean NOT NULL DEFAULT false,
    sort_order      integer NOT NULL DEFAULT 0,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_field_definition_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_field_definition_key UNIQUE (organisation_id, sector_code, field_key),
    CONSTRAINT fk_field_definition_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code),
    CONSTRAINT ck_field_definition_options CHECK ((field_type IN ('SELECT', 'MULTI_SELECT')) = (jsonb_array_length(options) > 0))
);

CREATE TABLE category_field (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    category_id     uuid NOT NULL,
    field_id        uuid NOT NULL,
    sort_order      integer NOT NULL DEFAULT 0,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_category_field UNIQUE (category_id, field_id),
    CONSTRAINT fk_category_field_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id),
    CONSTRAINT fk_category_field_field FOREIGN KEY (organisation_id, field_id) REFERENCES field_definition (organisation_id, id)
);
CREATE INDEX ix_category_field_field ON category_field (field_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['organisation_sector', 'asset_category', 'field_definition', 'category_field']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- the catalogue is read only for the app (V7's default privileges granted it DML on these tables)
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON sector, sector_template, template_category, template_field FROM asset_app;
    END IF;
END
$$;

-- Permissions of Phase 2, and who holds them.
INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'SECTOR_MANAGE', 'Enable sectors for the organisation'),
    (gen_random_uuid(), 'CATEGORY_MANAGE', 'Edit the category tree and custom fields'),
    (gen_random_uuid(), 'ASSET_VIEW', 'View assets'),
    (gen_random_uuid(), 'ASSET_CREATE', 'Register assets'),
    (gen_random_uuid(), 'ASSET_EDIT', 'Edit assets'),
    (gen_random_uuid(), 'ASSET_IMPORT', 'Import assets from a spreadsheet'),
    (gen_random_uuid(), 'LABEL_PRINT', 'Print asset labels');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'SECTOR_MANAGE'), ('OWNER', 'CATEGORY_MANAGE'), ('OWNER', 'ASSET_VIEW'), ('OWNER', 'ASSET_CREATE'),
    ('OWNER', 'ASSET_EDIT'), ('OWNER', 'ASSET_IMPORT'), ('OWNER', 'LABEL_PRINT'),

    ('ADMIN', 'SECTOR_MANAGE'), ('ADMIN', 'CATEGORY_MANAGE'), ('ADMIN', 'ASSET_VIEW'), ('ADMIN', 'ASSET_CREATE'),
    ('ADMIN', 'ASSET_EDIT'), ('ADMIN', 'ASSET_IMPORT'), ('ADMIN', 'LABEL_PRINT'),

    ('ASSET_MANAGER', 'CATEGORY_MANAGE'), ('ASSET_MANAGER', 'ASSET_VIEW'), ('ASSET_MANAGER', 'ASSET_CREATE'),
    ('ASSET_MANAGER', 'ASSET_EDIT'), ('ASSET_MANAGER', 'ASSET_IMPORT'), ('ASSET_MANAGER', 'LABEL_PRINT'),

    ('FINANCE', 'ASSET_VIEW'),
    ('AUDITOR', 'ASSET_VIEW'),
    ('FIELD_OFFICER', 'ASSET_VIEW'), ('FIELD_OFFICER', 'ASSET_CREATE'), ('FIELD_OFFICER', 'ASSET_EDIT'),
    ('FIELD_OFFICER', 'LABEL_PRINT'),
    ('VIEWER', 'ASSET_VIEW')
) AS r (role_code, permission_code);
