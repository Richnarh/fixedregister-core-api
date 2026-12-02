-- Phase 9 shared block: inspection checklists with photos. A template lists the items to check (a tick, pass or
-- fail, a reading with its limits, a choice, text, a photo); an inspection of an asset, a location or a map feature
-- copies the items, records an answer per item (with photos) and ends PASS or FAIL. Other blocks start inspections
-- for their own records (a booking's check-out and return, a site audit) through context_type and context_id.

CREATE TABLE inspection_template (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    -- ROOM, HSE, ENCROACHMENT, OUTLET_AUDIT, CHECK_OUT, RETURN, GENERAL ...
    kind            text NOT NULL CHECK (kind ~ '^[A-Z][A-Z_]{1,39}$'),
    sector_code     text,
    category_id     uuid,
    -- [{"key", "label", "type", "required", "photoRequired", "options", "failValues", "unit", "min", "max", "raiseFault"}]
    items           jsonb NOT NULL CHECK (jsonb_typeof(items) = 'array'),
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_inspection_template_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_inspection_template_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id)
);

CREATE TABLE inspection (
    id                      uuid PRIMARY KEY,
    organisation_id         uuid NOT NULL REFERENCES organisation (id),
    -- INS-2026-00001, per organisation
    number                  text NOT NULL,
    template_id             uuid NOT NULL,
    template_name           text NOT NULL,
    kind                    text NOT NULL,
    -- the items as they were when the inspection began
    items                   jsonb NOT NULL CHECK (jsonb_typeof(items) = 'array'),
    subject_type            text NOT NULL CHECK (subject_type IN ('ASSET', 'LOCATION', 'FEATURE')),
    asset_id                uuid,
    location_id             uuid,
    feature_id              uuid,
    branch_id               uuid NOT NULL,
    sector_code             text,
    context_type            text CHECK (context_type IS NULL OR context_type ~ '^[A-Z][A-Z_]{1,39}$'),
    context_id              uuid,
    status                  text NOT NULL DEFAULT 'IN_PROGRESS' CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    result                  text CHECK (result IN ('PASS', 'FAIL')),
    passed                  integer NOT NULL DEFAULT 0,
    failed                  integer NOT NULL DEFAULT 0,
    faults_raised           integer NOT NULL DEFAULT 0,
    inspector_membership_id uuid,
    started_at              timestamptz NOT NULL,
    completed_at            timestamptz,
    lat                     numeric(9, 6) CHECK (lat BETWEEN -90 AND 90),
    lng                     numeric(9, 6) CHECK (lng BETWEEN -180 AND 180),
    note                    text CHECK (note IS NULL OR length(note) <= 2000),
    version                 bigint NOT NULL DEFAULT 0,
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              text,
    updated_at              timestamptz,
    updated_by              text,
    deleted_at              timestamptz,
    CONSTRAINT uq_inspection_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_inspection_number UNIQUE (organisation_id, number),
    CONSTRAINT ck_inspection_subject CHECK (num_nonnulls(asset_id, location_id, feature_id) = 1),
    CONSTRAINT ck_inspection_place CHECK ((lat IS NULL) = (lng IS NULL)),
    CONSTRAINT fk_inspection_template FOREIGN KEY (organisation_id, template_id) REFERENCES inspection_template (organisation_id, id),
    CONSTRAINT fk_inspection_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_inspection_location FOREIGN KEY (organisation_id, location_id) REFERENCES location (organisation_id, id),
    CONSTRAINT fk_inspection_feature FOREIGN KEY (organisation_id, feature_id) REFERENCES map_feature (organisation_id, id),
    CONSTRAINT fk_inspection_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id)
);
CREATE INDEX ix_inspection_asset ON inspection (organisation_id, asset_id, started_at DESC);
CREATE INDEX ix_inspection_context ON inspection (organisation_id, context_type, context_id);

CREATE TABLE inspection_answer (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    inspection_id            uuid NOT NULL,
    item_key                 text NOT NULL CHECK (item_key ~ '^[a-z][a-z0-9_]{0,39}$'),
    value                    text CHECK (value IS NULL OR length(value) <= 2000),
    passed                   boolean,
    note                     text CHECK (note IS NULL OR length(note) <= 1000),
    -- the photos (media ids, attached to the inspection)
    media_ids                jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(media_ids) = 'array'),
    answered_at              timestamptz NOT NULL,
    answered_by_membership_id uuid,
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_inspection_answer UNIQUE (organisation_id, inspection_id, item_key),
    CONSTRAINT fk_inspection_answer_inspection FOREIGN KEY (organisation_id, inspection_id) REFERENCES inspection (organisation_id, id)
);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['inspection_template', 'inspection', 'inspection_answer']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- photos of an inspection are its own media target: 'inspection' joins whatever the list holds by now (migrations
-- of other sessions may have added to it), rather than the list being written out again
DO $$
DECLARE
    def text;
BEGIN
    SELECT pg_get_constraintdef(c.oid) INTO def FROM pg_constraint c
    WHERE c.conrelid = 'media'::regclass AND c.conname = 'media_target_type_check';
    IF def IS NOT NULL AND position('''inspection''' IN def) = 0 THEN
        EXECUTE 'ALTER TABLE media DROP CONSTRAINT media_target_type_check';
        EXECUTE 'ALTER TABLE media ADD CONSTRAINT media_target_type_check ' || replace(def, 'ARRAY[', 'ARRAY[''inspection''::text, ');
    END IF;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'INSPECTION_PERFORM', 'Carry out inspections with their checklists and photos'),
    (gen_random_uuid(), 'INSPECTION_MANAGE', 'Manage inspection checklists');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'INSPECTION_PERFORM'), ('OWNER', 'INSPECTION_MANAGE'),
    ('ADMIN', 'INSPECTION_PERFORM'), ('ADMIN', 'INSPECTION_MANAGE'),
    ('ASSET_MANAGER', 'INSPECTION_PERFORM'), ('ASSET_MANAGER', 'INSPECTION_MANAGE'),
    ('FIELD_OFFICER', 'INSPECTION_PERFORM'), ('TECHNICIAN', 'INSPECTION_PERFORM')) AS r (role_code, permission_code);
