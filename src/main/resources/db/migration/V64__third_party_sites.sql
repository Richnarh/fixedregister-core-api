-- Phase 9 shared block: assets at third-party sites (fridges at customer outlets, transformers at customer sites,
-- routers at customer premises). A site belongs to a customer (a third party) and is served by a branch; an asset
-- placed there is WITH_THIRD_PARTY (event SENT_TO_THIRD_PARTY) and held until it is recovered (RETURNED_FROM_THIRD_PARTY,
-- back to a branch) or written off as lost (MISSING). Field audits record which placed assets were found, optionally
-- with an inspection of each (context SITE_AUDIT).

CREATE TABLE customer_site (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    code            text NOT NULL CHECK (length(btrim(code)) BETWEEN 1 AND 40),
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    third_party_id  uuid,
    branch_id       uuid NOT NULL,
    sector_code     text,
    address         text CHECK (address IS NULL OR length(address) <= 300),
    contact_name    text CHECK (contact_name IS NULL OR length(contact_name) <= 120),
    contact_phone   text CHECK (contact_phone IS NULL OR length(contact_phone) <= 30),
    lat             numeric(9, 6) CHECK (lat BETWEEN -90 AND 90),
    lng             numeric(9, 6) CHECK (lng BETWEEN -180 AND 180),
    feature_id      uuid,
    status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    note            text CHECK (note IS NULL OR length(note) <= 1000),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_customer_site_org_id UNIQUE (organisation_id, id),
    CONSTRAINT ck_customer_site_place CHECK ((lat IS NULL) = (lng IS NULL)),
    CONSTRAINT fk_customer_site_third_party FOREIGN KEY (organisation_id, third_party_id) REFERENCES third_party (organisation_id, id),
    CONSTRAINT fk_customer_site_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_customer_site_feature FOREIGN KEY (organisation_id, feature_id) REFERENCES map_feature (organisation_id, id)
);
CREATE UNIQUE INDEX uq_customer_site_code ON customer_site (organisation_id, upper(code)) WHERE deleted_at IS NULL;

CREATE TABLE site_placement (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    site_id                   uuid NOT NULL,
    asset_id                  uuid NOT NULL,
    status                    text NOT NULL DEFAULT 'PLACED' CHECK (status IN ('PLACED', 'RECOVERY_REQUESTED', 'RECOVERED', 'LOST')),
    agreement_ref             text CHECK (agreement_ref IS NULL OR length(agreement_ref) <= 80),
    deposit                   numeric(14, 2) CHECK (deposit IS NULL OR deposit >= 0),
    placed_at                 timestamptz NOT NULL,
    placed_by_membership_id   uuid,
    recovery_reason           text CHECK (recovery_reason IS NULL OR length(recovery_reason) <= 500),
    recovery_due              date,
    closed_at                 timestamptz,
    closed_by_membership_id   uuid,
    outcome_note              text CHECK (outcome_note IS NULL OR length(outcome_note) <= 1000),
    last_audit_at             timestamptz,
    last_found                boolean,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_site_placement_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_site_placement_site FOREIGN KEY (organisation_id, site_id) REFERENCES customer_site (organisation_id, id),
    CONSTRAINT fk_site_placement_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
-- an asset is at one site at a time
CREATE UNIQUE INDEX uq_site_placement_open ON site_placement (organisation_id, asset_id)
    WHERE status IN ('PLACED', 'RECOVERY_REQUESTED') AND deleted_at IS NULL;
CREATE INDEX ix_site_placement_site ON site_placement (organisation_id, site_id);

CREATE TABLE site_audit (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    site_id                uuid NOT NULL,
    audited_at             timestamptz NOT NULL,
    auditor_membership_id  uuid,
    lat                    numeric(9, 6) CHECK (lat BETWEEN -90 AND 90),
    lng                    numeric(9, 6) CHECK (lng BETWEEN -180 AND 180),
    found                  integer NOT NULL DEFAULT 0,
    missing                integer NOT NULL DEFAULT 0,
    note                   text CHECK (note IS NULL OR length(note) <= 1000),
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT uq_site_audit_org_id UNIQUE (organisation_id, id),
    CONSTRAINT ck_site_audit_place CHECK ((lat IS NULL) = (lng IS NULL)),
    CONSTRAINT fk_site_audit_site FOREIGN KEY (organisation_id, site_id) REFERENCES customer_site (organisation_id, id)
);

CREATE TABLE site_audit_line (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    audit_id        uuid NOT NULL,
    placement_id    uuid NOT NULL,
    asset_id        uuid NOT NULL,
    found           boolean NOT NULL,
    note            text CHECK (note IS NULL OR length(note) <= 500),
    inspection_id   uuid,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_site_audit_line UNIQUE (organisation_id, audit_id, placement_id),
    CONSTRAINT fk_site_audit_line_audit FOREIGN KEY (organisation_id, audit_id) REFERENCES site_audit (organisation_id, id),
    CONSTRAINT fk_site_audit_line_placement FOREIGN KEY (organisation_id, placement_id) REFERENCES site_placement (organisation_id, id)
);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['customer_site', 'site_placement', 'site_audit', 'site_audit_line']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'SITE_MANAGE', 'Manage customer sites, place assets there and recover them'),
    (gen_random_uuid(), 'SITE_AUDIT', 'Audit the assets placed at customer sites');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'SITE_MANAGE'), ('OWNER', 'SITE_AUDIT'), ('ADMIN', 'SITE_MANAGE'), ('ADMIN', 'SITE_AUDIT'),
    ('ASSET_MANAGER', 'SITE_MANAGE'), ('ASSET_MANAGER', 'SITE_AUDIT'), ('FIELD_OFFICER', 'SITE_AUDIT')) AS r (role_code, permission_code);
