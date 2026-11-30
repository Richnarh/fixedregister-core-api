-- Phase 4 Part A: transfers between organisations.
--
-- Transfers are the one place two organisations share rows. org_transfer and its child tables have no
-- organisation_id: they carry the sender and the receiver, and row-level security lets each side see its own
-- transfers (the receiver only once the transfer is sent to it, never drafts or pending sender approval). Child
-- tables follow their transfer; timeline events and approvals marked SENDER stay with the sender. Everything else
-- (asset_lineage, organisation_transfer_settings) is an ordinary single-tenant table.
--
-- A transferred-out asset gets the final status TRANSFERRED_OUT (like DISPOSED: read only, out of the inventory),
-- the receiver's asset records how it was acquired, and the sender's code is kept on it as an EXTERNAL alias.

-- ---- the asset side

ALTER TABLE asset DROP CONSTRAINT asset_status_check;
ALTER TABLE asset ADD CONSTRAINT asset_status_check
    CHECK (status IN ('IN_USE', 'IN_STORE', 'UNDER_REPAIR', 'MISSING', 'IN_TRANSIT', 'WITH_THIRD_PARTY', 'DISPOSED',
                      'TRANSFERRED_OUT'));
ALTER TABLE asset ADD COLUMN acquisition_type text
    CHECK (acquisition_type IN ('PURCHASE', 'DONATION', 'LEASE', 'TRANSFER_IN', 'CONSTRUCTED', 'OTHER'));

ALTER TABLE asset_code_alias DROP CONSTRAINT asset_code_alias_kind_check;
ALTER TABLE asset_code_alias ADD CONSTRAINT asset_code_alias_kind_check
    CHECK (kind IN ('CURRENT', 'ALIAS', 'RETIRED', 'EXTERNAL'));

-- ---- settings (one row per organisation; defaults apply without a row)

CREATE TABLE organisation_transfer_settings (
    id                 uuid PRIMARY KEY,
    organisation_id    uuid NOT NULL UNIQUE REFERENCES organisation (id),
    approvers_required integer NOT NULL DEFAULT 1 CHECK (approvers_required IN (1, 2)),
    -- above this value (the transfer's price, else its assets' cost) two approvers are needed; null: never
    approval_threshold numeric(18, 2) CHECK (approval_threshold >= 0),
    expiry_days        integer NOT NULL DEFAULT 14 CHECK (expiry_days BETWEEN 3 AND 60),
    show_in_directory  boolean NOT NULL DEFAULT true,
    version            bigint NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         text,
    updated_at         timestamptz,
    updated_by         text,
    deleted_at         timestamptz
);

-- ---- the transfer and its rows (two-sided)

CREATE TABLE org_transfer (
    id                 uuid PRIMARY KEY,
    -- TR-2026-00001, per sender
    number             text NOT NULL,
    sender_org_id      uuid NOT NULL REFERENCES organisation (id),
    receiver_org_id    uuid NOT NULL REFERENCES organisation (id),
    -- the names and codes as they were when sent, so neither side reads the other's organisation row
    sender_org_name    text NOT NULL,
    sender_org_code    text NOT NULL,
    receiver_org_name  text NOT NULL,
    receiver_org_code  text NOT NULL,
    status             text NOT NULL DEFAULT 'DRAFT'
                           CHECK (status IN ('DRAFT', 'PENDING_SENDER_APPROVAL', 'PENDING_RECEIVER', 'CHANGES_REQUESTED',
                                             'ACCEPTED', 'IN_TRANSIT', 'COMPLETED', 'REJECTED', 'CANCELLED', 'EXPIRED')),
    reason             text NOT NULL CHECK (reason IN ('SALE', 'DONATION', 'LEASE_END', 'GROUP_RESTRUCTURE', 'PROJECT_HANDOVER', 'OTHER')),
    reason_note        text CHECK (reason_note IS NULL OR length(reason_note) <= 1000),
    handover_mode      text NOT NULL DEFAULT 'SCAN' CHECK (handover_mode IN ('SCAN', 'IMMEDIATE')),
    price              numeric(18, 2) CHECK (price >= 0),
    currency           text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    terms              text CHECK (terms IS NULL OR length(terms) <= 4000),
    note_to_receiver   text CHECK (note_to_receiver IS NULL OR length(note_to_receiver) <= 2000),
    -- the receiver's last note (request changes, reject)
    receiver_note      text CHECK (receiver_note IS NULL OR length(receiver_note) <= 2000),
    expires_at         timestamptz,
    submitted_at       timestamptz,
    sent_at            timestamptz,
    accepted_at        timestamptz,
    completed_at       timestamptz,
    closed_at          timestamptz,
    cancelled_reason   text CHECK (cancelled_reason IS NULL OR length(cancelled_reason) <= 1000),
    -- the certificate check's code: random, never the id
    public_code        text UNIQUE CHECK (public_code IS NULL OR public_code ~ '^[A-Za-z0-9_-]{16,64}$'),
    sender_branch_id   uuid NOT NULL,
    receiver_branch_id uuid,
    created_by_membership_id uuid NOT NULL,
    accepted_by_membership_id uuid,
    -- the Phase 3 movement of the hand-over (the sender's), set at dispatch
    movement_id        uuid,
    version            bigint NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         text,
    updated_at         timestamptz,
    updated_by         text,
    deleted_at         timestamptz,
    CONSTRAINT uq_org_transfer_number UNIQUE (sender_org_id, number),
    CONSTRAINT ck_org_transfer_two_sides CHECK (sender_org_id <> receiver_org_id),
    CONSTRAINT fk_org_transfer_sender_branch FOREIGN KEY (sender_org_id, sender_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_org_transfer_receiver_branch FOREIGN KEY (receiver_org_id, receiver_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_org_transfer_creator FOREIGN KEY (sender_org_id, created_by_membership_id) REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_org_transfer_accepter FOREIGN KEY (receiver_org_id, accepted_by_membership_id) REFERENCES membership (organisation_id, id)
);
CREATE INDEX ix_org_transfer_sender ON org_transfer (sender_org_id, status, created_at);
CREATE INDEX ix_org_transfer_receiver ON org_transfer (receiver_org_id, status, sent_at);
CREATE INDEX ix_org_transfer_expiry ON org_transfer (expires_at) WHERE status = 'PENDING_RECEIVER';

CREATE TABLE org_transfer_item (
    id                 uuid PRIMARY KEY,
    transfer_id        uuid NOT NULL REFERENCES org_transfer (id),
    -- the sender's asset: never sent to the receiver by the API
    source_asset_id    uuid NOT NULL,
    -- the shared fields as they were when the transfer was sent (what the receiver sees)
    snapshot           jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(snapshot) = 'object'),
    -- what the sender chose to share: {"specifications": true, "cost": false, "maintenance": false, "fields": {...}}
    share              jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(share) = 'object'),
    price_share        numeric(18, 2) CHECK (price_share >= 0),
    status             text NOT NULL DEFAULT 'INCLUDED' CHECK (status IN ('INCLUDED', 'RECEIVED', 'SHORT', 'REFUSED')),
    condition_dispatch text CHECK (condition_dispatch IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    condition_receipt  text CHECK (condition_receipt IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    -- the receiver's mapping
    target_category_id uuid,
    target_branch_id   uuid,
    target_location_id uuid,
    target_code        text CHECK (target_code IS NULL OR length(target_code) BETWEEN 1 AND 60),
    -- the code was generated from the receiver's pattern (else typed)
    target_code_generated boolean NOT NULL DEFAULT false,
    acquisition_cost   numeric(18, 2) CHECK (acquisition_cost >= 0),
    -- the receiver's asset, created at completion
    target_asset_id    uuid,
    version            bigint NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         text,
    updated_at         timestamptz,
    updated_by         text,
    deleted_at         timestamptz,
    CONSTRAINT uq_org_transfer_item UNIQUE (transfer_id, source_asset_id)
);
CREATE INDEX ix_org_transfer_item_source ON org_transfer_item (source_asset_id);

CREATE TABLE org_transfer_file (
    id               uuid PRIMARY KEY,
    transfer_id      uuid NOT NULL REFERENCES org_transfer (id),
    item_id          uuid NOT NULL REFERENCES org_transfer_item (id),
    -- the sender's file: its key is never sent to the receiver
    source_media_id  uuid NOT NULL,
    kind             text NOT NULL CHECK (kind IN ('PHOTO', 'VIDEO', 'DOCUMENT')),
    label            text CHECK (label IS NULL OR length(label) <= 300),
    content_type     text,
    size             bigint CHECK (size >= 0),
    checksum         text,
    target_media_id  uuid,
    copy_status      text NOT NULL DEFAULT 'PENDING' CHECK (copy_status IN ('PENDING', 'COPIED', 'FAILED')),
    attempts         integer NOT NULL DEFAULT 0,
    last_error       text,
    next_attempt_at  timestamptz,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_org_transfer_file UNIQUE (item_id, source_media_id)
);
CREATE INDEX ix_org_transfer_file_copy ON org_transfer_file (copy_status, next_attempt_at) WHERE copy_status <> 'COPIED';

CREATE TABLE org_transfer_approval (
    id            uuid PRIMARY KEY,
    transfer_id   uuid NOT NULL REFERENCES org_transfer (id),
    side          text NOT NULL CHECK (side IN ('SENDER', 'RECEIVER')),
    -- which round of approval (a resubmission after changes starts a new one)
    round         integer NOT NULL DEFAULT 1 CHECK (round >= 1),
    -- the membership of the side's organisation
    membership_id uuid NOT NULL,
    member_name   text,
    decision      text NOT NULL CHECK (decision IN ('APPROVED', 'DECLINED', 'ACCEPTED', 'REJECTED', 'CHANGES_REQUESTED')),
    note          text CHECK (note IS NULL OR length(note) <= 2000),
    decided_at    timestamptz NOT NULL,
    version       bigint NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    text,
    updated_at    timestamptz,
    updated_by    text,
    deleted_at    timestamptz
);
CREATE INDEX ix_org_transfer_approval ON org_transfer_approval (transfer_id, side, round);

CREATE TABLE org_transfer_event (
    id            uuid PRIMARY KEY,
    transfer_id   uuid NOT NULL REFERENCES org_transfer (id),
    type          text NOT NULL CHECK (type ~ '^[A-Z][A-Z_]{2,39}$'),
    -- BOTH: on both timelines; SENDER: the sender's internal steps (drafting, internal approval)
    visibility    text NOT NULL DEFAULT 'BOTH' CHECK (visibility IN ('BOTH', 'SENDER', 'RECEIVER')),
    actor_org_id  uuid,
    actor_id      uuid,
    actor_name    text,
    at            timestamptz NOT NULL,
    data          jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(data) = 'object'),
    version       bigint NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    text,
    updated_at    timestamptz,
    updated_by    text,
    deleted_at    timestamptz
);
CREATE INDEX ix_org_transfer_event ON org_transfer_event (transfer_id, at);

-- ---- lineage (single-tenant: each organisation sees its own part)

CREATE TABLE asset_lineage (
    id               uuid PRIMARY KEY,
    organisation_id  uuid NOT NULL REFERENCES organisation (id),
    -- the same for every record of one physical asset across organisations
    lineage_id       uuid NOT NULL,
    asset_id         uuid NOT NULL,
    sequence         integer NOT NULL CHECK (sequence >= 1),
    from_transfer_id uuid REFERENCES org_transfer (id),
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_asset_lineage_asset UNIQUE (asset_id),
    CONSTRAINT fk_asset_lineage_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_asset_lineage ON asset_lineage (lineage_id);

-- ---- row-level security

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['organisation_transfer_settings', 'asset_lineage']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- the transfer: the sender always; the receiver once it was sent (not a draft or waiting for the sender's approval)
ALTER TABLE org_transfer ENABLE ROW LEVEL SECURITY;
ALTER TABLE org_transfer FORCE ROW LEVEL SECURITY;
CREATE POLICY two_sided ON org_transfer
    USING (sender_org_id = app_current_org()
           OR (receiver_org_id = app_current_org() AND status NOT IN ('DRAFT', 'PENDING_SENDER_APPROVAL')))
    WITH CHECK (sender_org_id = app_current_org() OR receiver_org_id = app_current_org());

-- items and files: wherever their transfer is visible (the subquery is itself under the transfer's policy)
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['org_transfer_item', 'org_transfer_file']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY two_sided ON %I USING (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id)) '
                       'WITH CHECK (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id))', t);
    END LOOP;
END
$$;

-- approvals and events: as their transfer, except that what is marked for one side stays with it
ALTER TABLE org_transfer_approval ENABLE ROW LEVEL SECURITY;
ALTER TABLE org_transfer_approval FORCE ROW LEVEL SECURITY;
CREATE POLICY two_sided ON org_transfer_approval
    USING (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id
                   AND (tr.sender_org_id = app_current_org() OR side = 'RECEIVER')))
    WITH CHECK (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id
                        AND ((side = 'SENDER' AND tr.sender_org_id = app_current_org())
                             OR (side = 'RECEIVER' AND tr.receiver_org_id = app_current_org()))));

ALTER TABLE org_transfer_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE org_transfer_event FORCE ROW LEVEL SECURITY;
CREATE POLICY two_sided ON org_transfer_event
    USING (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id
                   AND ((tr.sender_org_id = app_current_org() AND visibility IN ('BOTH', 'SENDER'))
                        OR (tr.receiver_org_id = app_current_org() AND visibility IN ('BOTH', 'RECEIVER')))))
    WITH CHECK (EXISTS (SELECT 1 FROM org_transfer tr WHERE tr.id = transfer_id));

-- ---- the organisation directory
--
-- Finding the receiver needs other organisations' names, which row-level security hides. These functions, owned by
-- the migration role, return only what the spec allows (id, name, code, region, logo key) of verified, active
-- organisations: by exact code, or by name among those listed in the directory. The owner reads organisation and
-- organisation_transfer_settings through a read-only policy of its own (only where the app has a role of its own,
-- as in V34); asset_app can only call the functions.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY directory_scan ON organisation FOR SELECT TO %I USING (true)', current_user);
        EXECUTE format('CREATE POLICY directory_scan ON organisation_transfer_settings FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION org_directory_lookup(org_code text)
    RETURNS TABLE (id uuid, name text, code text, region_code text, logo_key text)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT o.id, o.name, o.code, o.region_code, o.logo_key FROM organisation o
WHERE o.code = upper(btrim(org_code)) AND o.verification_status = 'VERIFIED' AND o.status = 'ACTIVE' AND o.deleted_at IS NULL
$$;

CREATE FUNCTION org_directory_search(q text, max_rows integer)
    RETURNS TABLE (id uuid, name text, code text, region_code text, logo_key text)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT o.id, o.name, o.code, o.region_code, o.logo_key FROM organisation o
LEFT JOIN organisation_transfer_settings s ON s.organisation_id = o.id AND s.deleted_at IS NULL
WHERE o.verification_status = 'VERIFIED' AND o.status = 'ACTIVE' AND o.deleted_at IS NULL
  AND COALESCE(s.show_in_directory, true)
  AND length(btrim(q)) >= 2 AND o.name ILIKE '%' || replace(replace(replace(btrim(q), '\', '\\'), '%', '\%'), '_', '\_') || '%'
ORDER BY o.name
LIMIT LEAST(GREATEST(max_rows, 1), 50)
$$;

REVOKE ALL ON FUNCTION org_directory_lookup(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION org_directory_search(text, integer) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION org_directory_lookup(text) TO asset_app;
        GRANT EXECUTE ON FUNCTION org_directory_search(text, integer) TO asset_app;
    END IF;
END
$$;

-- ---- permissions

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'TRANSFER_VIEW', 'View transfers between organisations'),
    (gen_random_uuid(), 'TRANSFER_CREATE', 'Prepare and send transfers to other organisations'),
    (gen_random_uuid(), 'TRANSFER_APPROVE', 'Approve outgoing transfers'),
    (gen_random_uuid(), 'TRANSFER_ACCEPT', 'Map and accept incoming transfers'),
    (gen_random_uuid(), 'TRANSFER_DISPATCH', 'Scan assets out for a transfer'),
    (gen_random_uuid(), 'TRANSFER_RECEIVE', 'Scan assets in from a transfer'),
    (gen_random_uuid(), 'TRANSFER_SETTINGS', 'Set transfer approvals, expiry and the directory listing');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'TRANSFER_VIEW'), ('OWNER', 'TRANSFER_CREATE'), ('OWNER', 'TRANSFER_APPROVE'), ('OWNER', 'TRANSFER_ACCEPT'),
    ('OWNER', 'TRANSFER_DISPATCH'), ('OWNER', 'TRANSFER_RECEIVE'), ('OWNER', 'TRANSFER_SETTINGS'),
    ('ADMIN', 'TRANSFER_VIEW'), ('ADMIN', 'TRANSFER_CREATE'), ('ADMIN', 'TRANSFER_APPROVE'), ('ADMIN', 'TRANSFER_ACCEPT'),
    ('ADMIN', 'TRANSFER_DISPATCH'), ('ADMIN', 'TRANSFER_RECEIVE'), ('ADMIN', 'TRANSFER_SETTINGS'),
    ('ASSET_MANAGER', 'TRANSFER_VIEW'), ('ASSET_MANAGER', 'TRANSFER_CREATE'), ('ASSET_MANAGER', 'TRANSFER_ACCEPT'),
    ('ASSET_MANAGER', 'TRANSFER_DISPATCH'), ('ASSET_MANAGER', 'TRANSFER_RECEIVE'),
    ('FINANCE', 'TRANSFER_VIEW'), ('FINANCE', 'TRANSFER_APPROVE'),
    ('AUDITOR', 'TRANSFER_VIEW'),
    ('FIELD_OFFICER', 'TRANSFER_DISPATCH'), ('FIELD_OFFICER', 'TRANSFER_RECEIVE')
) AS r (role_code, permission_code);
