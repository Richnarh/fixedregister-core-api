-- Phase 9, the Real Estate and Facilities pack's features: the property tree (the locations as property > block > floor
-- > unit, with who occupies each unit), leases and their tenants' fault page, and the document vault.
--
--   re_lease     a unit's lease: the tenant, the term, the rent; one active lease per unit; reminded before it ends; a
--                tenant link (only its hash is kept) opens a page where the tenant reports a fault without an account
--   re_document  a property's document (title deed, site plan, permit, insurance, certificate): its file, reference and
--                expiry (reminded before it expires)

CREATE TABLE re_lease (
    id                uuid PRIMARY KEY,
    organisation_id   uuid NOT NULL REFERENCES organisation (id),
    location_id       uuid NOT NULL,
    tenant_name       text NOT NULL CHECK (length(tenant_name) BETWEEN 1 AND 160),
    tenant_phone      text CHECK (tenant_phone IS NULL OR length(tenant_phone) <= 30),
    tenant_email      text CHECK (tenant_email IS NULL OR length(tenant_email) <= 254),
    starts_on         date NOT NULL,
    ends_on           date NOT NULL,
    rent_amount       numeric(14, 2) NOT NULL CHECK (rent_amount >= 0),
    rent_period       text NOT NULL DEFAULT 'MONTHLY' CHECK (rent_period IN ('MONTHLY', 'QUARTERLY', 'YEARLY')),
    currency          text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    deposit           numeric(14, 2) CHECK (deposit >= 0),
    status            text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ENDED')),
    ended_on          date,
    notes             text CHECK (notes IS NULL OR length(notes) <= 1000),
    tenant_token_hash text,
    tenant_link_at    timestamptz,
    -- the end date last reminded about (a renewal moves the date, and the reminder comes again)
    alerted_for       date,
    version           bigint NOT NULL DEFAULT 0,
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        text,
    updated_at        timestamptz,
    updated_by        text,
    deleted_at        timestamptz,
    CONSTRAINT ck_re_lease_term CHECK (ends_on >= starts_on),
    CONSTRAINT ck_re_lease_ended CHECK ((status = 'ENDED') = (ended_on IS NOT NULL))
);
CREATE UNIQUE INDEX uq_re_lease_active ON re_lease (location_id) WHERE status = 'ACTIVE' AND deleted_at IS NULL;
CREATE UNIQUE INDEX uq_re_lease_token ON re_lease (tenant_token_hash) WHERE tenant_token_hash IS NOT NULL;

CREATE TABLE re_document (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    location_id     uuid NOT NULL,
    doc_type        text NOT NULL CHECK (doc_type IN ('TITLE_DEED', 'SITE_PLAN', 'BUILDING_PERMIT', 'LEASE_AGREEMENT', 'INSURANCE',
                                                       'FIRE_CERTIFICATE', 'VALUATION', 'SURVEY', 'TAX_RECEIPT', 'OTHER')),
    title           text NOT NULL CHECK (length(title) BETWEEN 1 AND 200),
    reference       text CHECK (reference IS NULL OR length(reference) <= 100),
    issued_on       date,
    expires_on      date,
    media_id        uuid NOT NULL,
    notes           text CHECK (notes IS NULL OR length(notes) <= 1000),
    alerted_for     date,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_re_document_dates CHECK (expires_on IS NULL OR issued_on IS NULL OR expires_on >= issued_on)
);
CREATE INDEX ix_re_document_location ON re_document (location_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['re_lease', 're_document']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- a document's file is its own media target (joins whatever the list holds by now)
DO $$
DECLARE
    def text;
BEGIN
    SELECT pg_get_constraintdef(c.oid) INTO def FROM pg_constraint c
    WHERE c.conrelid = 'media'::regclass AND c.conname = 'media_target_type_check';
    IF def IS NOT NULL AND position('''re_document''' IN def) = 0 THEN
        EXECUTE 'ALTER TABLE media DROP CONSTRAINT media_target_type_check';
        EXECUTE 'ALTER TABLE media ADD CONSTRAINT media_target_type_check ' || replace(def, 'ARRAY[', 'ARRAY[''re_document''::text, ');
    END IF;
END
$$;

-- the tenant page finds its lease (and organisation) by the link's hash; the organisations with something to remind
CREATE FUNCTION re_lease_by_token(hash text) RETURNS TABLE (organisation_id uuid, lease_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT l.organisation_id, l.id FROM re_lease l
WHERE l.tenant_token_hash = hash AND l.status = 'ACTIVE' AND l.deleted_at IS NULL
$$;
CREATE FUNCTION re_orgs_with_dates_due(until date) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT organisation_id FROM re_lease
WHERE status = 'ACTIVE' AND deleted_at IS NULL AND ends_on <= until AND alerted_for IS DISTINCT FROM ends_on
UNION
SELECT organisation_id FROM re_document
WHERE deleted_at IS NULL AND expires_on IS NOT NULL AND expires_on <= until AND alerted_for IS DISTINCT FROM expires_on
$$;
REVOKE ALL ON FUNCTION re_lease_by_token(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION re_orgs_with_dates_due(date) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION re_lease_by_token(text) TO asset_app;
        GRANT EXECUTE ON FUNCTION re_orgs_with_dates_due(date) TO asset_app;
    END IF;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'PROPERTY_VIEW', 'See the property tree, leases and the document vault'),
    (gen_random_uuid(), 'PROPERTY_MANAGE', 'Manage leases, tenant links and property documents');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'PROPERTY_VIEW'), ('OWNER', 'PROPERTY_MANAGE'),
    ('ADMIN', 'PROPERTY_VIEW'), ('ADMIN', 'PROPERTY_MANAGE'),
    ('ASSET_MANAGER', 'PROPERTY_VIEW'), ('ASSET_MANAGER', 'PROPERTY_MANAGE'),
    ('FINANCE', 'PROPERTY_VIEW'), ('AUDITOR', 'PROPERTY_VIEW'), ('FIELD_OFFICER', 'PROPERTY_VIEW'), ('TECHNICIAN', 'PROPERTY_VIEW')
) AS r (role_code, permission_code);

INSERT INTO notification_type (key, grp, urgency, default_channels, mandatory, digestible, description) VALUES
    ('RE_LEASE_ENDING', 'REMINDERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A lease ends soon or has ended'),
    ('RE_DOCUMENT_EXPIRING', 'REMINDERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A property document expires soon or has expired');
