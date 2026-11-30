-- Phase 3 foundation, shared by custody, movements, stock-take and exits.
--
-- 1. Two statuses for an asset that is away: IN_TRANSIT (a movement between dispatch and receipt) and
--    WITH_THIRD_PARTY (checked out to a repairer, hirer, lab ...). Only the workflows set them.
-- 2. The ledger's event types are listed in the API (AssetEventType); the database only checks their form, so
--    each workflow can add its own types without rewriting this constraint.
-- 3. Approval rules and the approvals they produce (movements and exits above a value).
-- 4. The Phase 3 permissions and their role grants.

ALTER TABLE asset DROP CONSTRAINT asset_status_check;
ALTER TABLE asset ADD CONSTRAINT asset_status_check
    CHECK (status IN ('IN_USE', 'IN_STORE', 'UNDER_REPAIR', 'MISSING', 'IN_TRANSIT', 'WITH_THIRD_PARTY', 'DISPOSED'));

ALTER TABLE asset_event DROP CONSTRAINT asset_event_event_type_check;
ALTER TABLE asset_event ADD CONSTRAINT asset_event_event_type_check CHECK (event_type ~ '^[A-Z][A-Z_]{2,39}$');
CREATE INDEX ix_asset_event_org_time ON asset_event (organisation_id, occurred_at);

-- Who approves what. A rule applies to a request of its subject (and kind, when set) whose value is at least
-- min_value; every rule that applies is one step, taken in level order. The approver is a member with
-- approver_role, or, when that is null, any member whose role holds the subject's approve permission.
CREATE TABLE approval_rule (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    subject_type    text NOT NULL CHECK (subject_type IN ('MOVEMENT', 'EXIT')),
    -- a movement type or exit type; null for every kind of the subject
    subject_kind    text CHECK (subject_kind IS NULL OR subject_kind ~ '^[A-Z][A-Z_]{1,39}$'),
    min_value       numeric(14, 2) NOT NULL DEFAULT 0 CHECK (min_value >= 0),
    level           integer NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 5),
    approver_role   text REFERENCES role (code),
    description     text,
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_approval_rule_org_id UNIQUE (organisation_id, id)
);
CREATE UNIQUE INDEX uq_approval_rule_active ON approval_rule
    (organisation_id, subject_type, COALESCE(subject_kind, ''), level, min_value) WHERE active AND deleted_at IS NULL;

-- One step of one request: PENDING until decided. A rejection ends the request (the later steps are CANCELLED).
CREATE TABLE approval (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    subject_type               text NOT NULL CHECK (subject_type IN ('MOVEMENT', 'EXIT')),
    subject_id                 uuid NOT NULL,
    rule_id                    uuid,
    level                      integer NOT NULL CHECK (level BETWEEN 1 AND 5),
    approver_role              text REFERENCES role (code),
    status                     text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    requested_by_membership_id uuid NOT NULL,
    decided_by_membership_id   uuid,
    decided_at                 timestamptz,
    note                       text CHECK (note IS NULL OR length(note) <= 1000),
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_approval_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_approval_rule FOREIGN KEY (organisation_id, rule_id) REFERENCES approval_rule (organisation_id, id),
    CONSTRAINT fk_approval_requested_by FOREIGN KEY (organisation_id, requested_by_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_approval_decided_by FOREIGN KEY (organisation_id, decided_by_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT ck_approval_decided CHECK ((status IN ('APPROVED', 'REJECTED')) = (decided_at IS NOT NULL))
);
CREATE INDEX ix_approval_subject ON approval (organisation_id, subject_type, subject_id);
CREATE INDEX ix_approval_pending ON approval (organisation_id, approver_role) WHERE status = 'PENDING';

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['approval_rule', 'approval']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'CUSTODY_MANAGE', 'Assign, return, check out and check in assets'),
    (gen_random_uuid(), 'CONDITION_REPORT', 'Record condition changes and damage reports'),
    (gen_random_uuid(), 'MOVEMENT_VIEW', 'View movements'),
    (gen_random_uuid(), 'MOVEMENT_CREATE', 'Request movements and move assets within a branch'),
    (gen_random_uuid(), 'MOVEMENT_APPROVE', 'Approve movements'),
    (gen_random_uuid(), 'MOVEMENT_DISPATCH', 'Dispatch movements'),
    (gen_random_uuid(), 'MOVEMENT_RECEIVE', 'Receive movements'),
    (gen_random_uuid(), 'THIRD_PARTY_MANAGE', 'Keep the register of third parties'),
    (gen_random_uuid(), 'STOCKTAKE_MANAGE', 'Start, reconcile and close stock-takes'),
    (gen_random_uuid(), 'STOCKTAKE_COUNT', 'Scan or tick assets in a stock-take'),
    (gen_random_uuid(), 'EXIT_REQUEST', 'Request an asset exit (sale, donation, scrapping ...)'),
    (gen_random_uuid(), 'EXIT_APPROVE', 'Approve asset exits'),
    (gen_random_uuid(), 'APPROVAL_RULE_MANAGE', 'Set who approves movements and exits'),
    (gen_random_uuid(), 'INVENTORY_VIEW', 'View inventory and the dashboard'),
    (gen_random_uuid(), 'REPORT_VIEW', 'Run reports and exports');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'CUSTODY_MANAGE'), ('OWNER', 'CONDITION_REPORT'), ('OWNER', 'MOVEMENT_VIEW'), ('OWNER', 'MOVEMENT_CREATE'),
    ('OWNER', 'MOVEMENT_APPROVE'), ('OWNER', 'MOVEMENT_DISPATCH'), ('OWNER', 'MOVEMENT_RECEIVE'), ('OWNER', 'THIRD_PARTY_MANAGE'),
    ('OWNER', 'STOCKTAKE_MANAGE'), ('OWNER', 'STOCKTAKE_COUNT'), ('OWNER', 'EXIT_REQUEST'), ('OWNER', 'EXIT_APPROVE'),
    ('OWNER', 'APPROVAL_RULE_MANAGE'), ('OWNER', 'INVENTORY_VIEW'), ('OWNER', 'REPORT_VIEW'),

    ('ADMIN', 'CUSTODY_MANAGE'), ('ADMIN', 'CONDITION_REPORT'), ('ADMIN', 'MOVEMENT_VIEW'), ('ADMIN', 'MOVEMENT_CREATE'),
    ('ADMIN', 'MOVEMENT_APPROVE'), ('ADMIN', 'MOVEMENT_DISPATCH'), ('ADMIN', 'MOVEMENT_RECEIVE'), ('ADMIN', 'THIRD_PARTY_MANAGE'),
    ('ADMIN', 'STOCKTAKE_MANAGE'), ('ADMIN', 'STOCKTAKE_COUNT'), ('ADMIN', 'EXIT_REQUEST'), ('ADMIN', 'EXIT_APPROVE'),
    ('ADMIN', 'APPROVAL_RULE_MANAGE'), ('ADMIN', 'INVENTORY_VIEW'), ('ADMIN', 'REPORT_VIEW'),

    ('ASSET_MANAGER', 'CUSTODY_MANAGE'), ('ASSET_MANAGER', 'CONDITION_REPORT'), ('ASSET_MANAGER', 'MOVEMENT_VIEW'),
    ('ASSET_MANAGER', 'MOVEMENT_CREATE'), ('ASSET_MANAGER', 'MOVEMENT_APPROVE'), ('ASSET_MANAGER', 'MOVEMENT_DISPATCH'),
    ('ASSET_MANAGER', 'MOVEMENT_RECEIVE'), ('ASSET_MANAGER', 'THIRD_PARTY_MANAGE'), ('ASSET_MANAGER', 'STOCKTAKE_MANAGE'),
    ('ASSET_MANAGER', 'STOCKTAKE_COUNT'), ('ASSET_MANAGER', 'EXIT_REQUEST'), ('ASSET_MANAGER', 'INVENTORY_VIEW'),
    ('ASSET_MANAGER', 'REPORT_VIEW'),

    ('FINANCE', 'MOVEMENT_VIEW'), ('FINANCE', 'EXIT_APPROVE'), ('FINANCE', 'INVENTORY_VIEW'), ('FINANCE', 'REPORT_VIEW'),

    ('AUDITOR', 'MOVEMENT_VIEW'), ('AUDITOR', 'INVENTORY_VIEW'), ('AUDITOR', 'REPORT_VIEW'),

    ('FIELD_OFFICER', 'CUSTODY_MANAGE'), ('FIELD_OFFICER', 'CONDITION_REPORT'), ('FIELD_OFFICER', 'MOVEMENT_VIEW'),
    ('FIELD_OFFICER', 'MOVEMENT_CREATE'), ('FIELD_OFFICER', 'MOVEMENT_DISPATCH'), ('FIELD_OFFICER', 'MOVEMENT_RECEIVE'),
    ('FIELD_OFFICER', 'STOCKTAKE_COUNT'), ('FIELD_OFFICER', 'EXIT_REQUEST'), ('FIELD_OFFICER', 'INVENTORY_VIEW'),

    ('VIEWER', 'MOVEMENT_VIEW'), ('VIEWER', 'INVENTORY_VIEW')
) AS r (role_code, permission_code);
