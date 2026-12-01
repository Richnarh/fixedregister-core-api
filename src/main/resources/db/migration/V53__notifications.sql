-- Phase 7 Part B: reminders and notifications. One service publishes every notice (NotificationService.publish):
-- it writes the in-app notification and one delivery per extra channel (email, SMS) in the business change's own
-- transaction; a worker sends the deliveries after commit, with retries, quiet hours, the daily digest and the
-- organisation's SMS allowance. Tracked dates (asset date fields, contract ends, preventive due dates) are reminded
-- by rules: offsets before the date, then every N days while overdue, with escalation.
--
-- The type catalogue and the templates are the platform's (global, read-only for the app). Everything else is a
-- tenant table under the standard policy.

-- ---- the catalogue (global)

CREATE TABLE notification_type (
    key              text PRIMARY KEY CHECK (key ~ '^[A-Z][A-Z0-9_]{2,59}$'),
    grp              text NOT NULL CHECK (grp IN ('SECURITY', 'ACCESS', 'APPROVALS', 'MOVEMENTS', 'TRANSFERS', 'MAINTENANCE', 'FINANCE',
                                                  'REMINDERS', 'BILLING', 'SYSTEM')),
    urgency          text NOT NULL DEFAULT 'NORMAL' CHECK (urgency IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    default_channels text[] NOT NULL DEFAULT '{IN_APP,EMAIL}',
    mandatory        boolean NOT NULL DEFAULT false,
    digestible       boolean NOT NULL DEFAULT true,
    description      text NOT NULL
);

CREATE TABLE notification_template (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    -- a type's own, or '*' for every type without one
    type_key   text NOT NULL,
    channel    text NOT NULL CHECK (channel IN ('EMAIL', 'SMS', 'IN_APP')),
    language   text NOT NULL DEFAULT 'en' CHECK (language ~ '^[a-z]{2}$'),
    subject    text,
    body       text NOT NULL,
    version    integer NOT NULL DEFAULT 1,
    CONSTRAINT uq_notification_template UNIQUE (type_key, channel, language)
);

INSERT INTO notification_template (type_key, channel, subject, body) VALUES
    ('*', 'EMAIL', '{{title}}', E'Hello {{name}},\n\n{{body}}\n\nOpen it: {{link}}\n\n{{signoff}}'),
    ('*', 'SMS', NULL, '{{orgName}}: {{title}}. {{link}}'),
    ('*', 'IN_APP', '{{title}}', '{{body}}');

INSERT INTO notification_type (key, grp, urgency, default_channels, mandatory, digestible, description) VALUES
    -- security and access
    ('SECURITY_NOTICE', 'SECURITY', 'HIGH', '{IN_APP,EMAIL}', true, false, 'A security change on your account'),
    -- approvals
    ('APPROVAL_NEEDED', 'APPROVALS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'Something waits for your approval'),
    -- movements and custody
    ('MOVEMENT_OVERDUE', 'MOVEMENTS', 'HIGH', '{IN_APP,EMAIL}', false, true, 'A movement is past its expected date'),
    ('CHECKOUT_OVERDUE', 'MOVEMENTS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A check-out is past its due date'),
    -- transfers between organisations
    ('TRANSFER_APPROVAL', 'TRANSFERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A transfer waits for your approval'),
    ('TRANSFER_INCOMING', 'TRANSFERS', 'NORMAL', '{IN_APP,EMAIL}', false, false, 'An organisation sends you a transfer'),
    ('TRANSFER_DECIDED', 'TRANSFERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'Your transfer was accepted, rejected or sent back'),
    ('TRANSFER_HANDOVER', 'TRANSFERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A transfer was dispatched, received or completed'),
    ('TRANSFER_EXPIRING', 'TRANSFERS', 'HIGH', '{IN_APP,EMAIL}', false, false, 'A transfer waiting for you expires soon'),
    ('TRANSFER_FILES', 'TRANSFERS', 'LOW', '{IN_APP,EMAIL}', false, true, 'The files of a transfer were copied, or not'),
    -- maintenance
    ('MAINTENANCE_FAULT_REPORTED', 'MAINTENANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A fault was reported'),
    ('MAINTENANCE_WO_ASSIGNED', 'MAINTENANCE', 'NORMAL', '{IN_APP,EMAIL}', false, false, 'A work order was assigned to you'),
    ('MAINTENANCE_PREVENTIVE', 'MAINTENANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'Preventive work is due or overdue'),
    ('MAINTENANCE_SLA', 'MAINTENANCE', 'HIGH', '{IN_APP,EMAIL}', false, false, 'A service-level target is close or missed'),
    ('MAINTENANCE_WO_COMPLETED', 'MAINTENANCE', 'LOW', '{IN_APP,EMAIL}', false, true, 'Work you asked for is completed'),
    ('MAINTENANCE_PART_LOW', 'MAINTENANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A part is below its minimum'),
    ('MAINTENANCE_CONTRACT_EXPIRING', 'MAINTENANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A service contract ends soon'),
    -- finance
    ('FINANCE_RUN_REVIEW', 'FINANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A depreciation run is ready for review'),
    ('FINANCE_PERIOD_POSTED', 'FINANCE', 'LOW', '{IN_APP,EMAIL}', false, true, 'A period was posted'),
    ('FINANCE_DISPOSAL', 'FINANCE', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A disposal needs you, or was carried out'),
    -- reminders
    ('REMINDER_DUE', 'REMINDERS', 'NORMAL', '{IN_APP,EMAIL}', false, true, 'A tracked date is coming up'),
    ('REMINDER_OVERDUE', 'REMINDERS', 'HIGH', '{IN_APP,EMAIL}', false, false, 'A tracked date has passed'),
    -- the platform
    ('SMS_ALLOWANCE_REACHED', 'SYSTEM', 'HIGH', '{IN_APP,EMAIL}', true, false, 'The organisation used its text messages for the month');

-- ---- tenant tables

CREATE TABLE notification_settings (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL UNIQUE REFERENCES organisation (id),
    sender_name            text CHECK (sender_name IS NULL OR length(sender_name) <= 120),
    reply_to               text CHECK (reply_to IS NULL OR length(reply_to) <= 254),
    signoff                text CHECK (signoff IS NULL OR length(signoff) <= 500),
    quiet_from             time NOT NULL DEFAULT '21:00',
    quiet_to               time NOT NULL DEFAULT '07:00',
    sms_allowance          integer NOT NULL DEFAULT 200 CHECK (sms_allowance >= 0),
    usage_month            date,
    sms_used               integer NOT NULL DEFAULT 0 CHECK (sms_used >= 0),
    -- the month the Owner and Admins were told the allowance ran out
    allowance_warned_month date,
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz
);

CREATE TABLE notification (
    id                      uuid PRIMARY KEY,
    organisation_id         uuid NOT NULL REFERENCES organisation (id),
    recipient_membership_id uuid NOT NULL,
    type_key                text NOT NULL REFERENCES notification_type (key),
    urgency                 text NOT NULL CHECK (urgency IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    title                   text NOT NULL CHECK (length(title) BETWEEN 1 AND 300),
    body                    text NOT NULL CHECK (length(body) <= 4000),
    entity_type             text CHECK (entity_type IS NULL OR entity_type ~ '^[a-z_]{2,40}$'),
    entity_id               uuid,
    -- the web page to open (a path of the app, e.g. /work-orders/<id>)
    link                    text CHECK (link IS NULL OR (link ~ '^/' AND length(link) <= 300)),
    branch_id               uuid,
    -- one notification per recipient and key: a job run twice, or a publish repeated, adds nothing
    dedupe_key              text CHECK (dedupe_key IS NULL OR length(dedupe_key) <= 300),
    read_at                 timestamptz,
    -- waiting for the recipient's daily digest email
    digest_pending          boolean NOT NULL DEFAULT false,
    version                 bigint NOT NULL DEFAULT 0,
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              text,
    updated_at              timestamptz,
    updated_by              text,
    deleted_at              timestamptz,
    CONSTRAINT uq_notification_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_notification_recipient FOREIGN KEY (organisation_id, recipient_membership_id) REFERENCES membership (organisation_id, id)
);
CREATE UNIQUE INDEX uq_notification_dedupe ON notification (organisation_id, recipient_membership_id, dedupe_key)
    WHERE dedupe_key IS NOT NULL;
CREATE INDEX ix_notification_inbox ON notification (organisation_id, recipient_membership_id, created_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_notification_unread ON notification (organisation_id, recipient_membership_id) WHERE read_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_notification_digest ON notification (organisation_id, recipient_membership_id) WHERE digest_pending;

CREATE TABLE delivery (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    notification_id uuid NOT NULL,
    channel         text NOT NULL CHECK (channel IN ('EMAIL', 'SMS')),
    to_address      text NOT NULL CHECK (length(to_address) <= 254),
    status          text NOT NULL DEFAULT 'QUEUED'
                        CHECK (status IN ('QUEUED', 'HELD_QUIET', 'SENT', 'DELIVERED', 'FAILED', 'FALLBACK')),
    attempts        integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz,
    provider        text,
    provider_id     text,
    error           text CHECK (error IS NULL OR length(error) <= 1000),
    cost            numeric(10, 4) CHECK (cost >= 0),
    sent_at         timestamptz,
    delivered_at    timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_delivery_notification FOREIGN KEY (organisation_id, notification_id) REFERENCES notification (organisation_id, id)
);
CREATE INDEX ix_delivery_due ON delivery (next_attempt_at) WHERE status IN ('QUEUED', 'HELD_QUIET');
CREATE INDEX ix_delivery_log ON delivery (organisation_id, created_at DESC);
CREATE INDEX ix_delivery_provider ON delivery (provider, provider_id) WHERE provider_id IS NOT NULL;

CREATE TABLE notification_preference (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    membership_id   uuid NOT NULL,
    -- a type's choice, or '*' for the member's quiet hours and digest
    type_key        text NOT NULL,
    channels        text[],
    digest          boolean,
    quiet_from      time,
    quiet_to        time,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_notification_preference UNIQUE (organisation_id, membership_id, type_key),
    CONSTRAINT fk_notification_preference_member FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id)
);

CREATE TABLE sms_consent (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    membership_id   uuid NOT NULL,
    phone_e164      text NOT NULL CHECK (phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    consented_at    timestamptz NOT NULL,
    withdrawn_at    timestamptz,
    source          text NOT NULL DEFAULT 'WEB' CHECK (source IN ('WEB', 'MOBILE', 'ADMIN')),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_sms_consent_member FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id)
);
CREATE UNIQUE INDEX uq_sms_consent_live ON sms_consent (organisation_id, membership_id) WHERE withdrawn_at IS NULL AND deleted_at IS NULL;

-- ---- tracked dates and reminder rules

CREATE TABLE tracked_date (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- where the date lives: an asset's date field, a service contract's end, a plan's due date
    source          text NOT NULL CHECK (source IN ('ASSET_FIELD', 'CONTRACT', 'PREVENTIVE')),
    entity_type     text NOT NULL CHECK (entity_type ~ '^[a-z_]{2,40}$'),
    entity_id       uuid NOT NULL,
    -- the field's key, 'contract_end' or 'preventive'
    kind            text NOT NULL CHECK (kind ~ '^[a-z][a-z0-9_]{1,59}$'),
    label           text NOT NULL CHECK (length(label) <= 300),
    asset_id        uuid,
    category_id     uuid,
    branch_id       uuid,
    sector_code     text,
    due_date        date NOT NULL,
    status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'RENEWED', 'CLOSED')),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_tracked_date UNIQUE (organisation_id, source, entity_id, kind)
);
CREATE INDEX ix_tracked_date_due ON tracked_date (organisation_id, due_date) WHERE status = 'ACTIVE' AND deleted_at IS NULL;

CREATE TABLE reminder_rule (
    id                 uuid PRIMARY KEY,
    organisation_id    uuid NOT NULL REFERENCES organisation (id),
    kind               text NOT NULL CHECK (kind ~ '^[a-z*][a-z0-9_]{0,59}$'),
    -- a category's own rule (and the categories below it); null: the organisation's rule for the kind
    category_id        uuid,
    offsets            integer[] NOT NULL DEFAULT '{60,30,7,0}',
    overdue_every_days integer NOT NULL DEFAULT 7 CHECK (overdue_every_days BETWEEN 0 AND 365),
    -- {"custodian": true, "branchManagers": true, "roles": ["ADMIN"], "members": [uuid...]}
    recipients         jsonb NOT NULL DEFAULT '{"custodian": true, "branchManagers": true}' CHECK (jsonb_typeof(recipients) = 'object'),
    -- [{"afterDays": 7, "add": {"branchManagers": true}}, {"afterDays": 14, "add": {"roles": ["ADMIN"]}}]
    escalation         jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(escalation) = 'array'),
    -- the channels of the custodian's reminders (others take their preferences)
    custodian_channels text[] NOT NULL DEFAULT '{IN_APP,EMAIL,SMS}',
    active             boolean NOT NULL DEFAULT true,
    version            bigint NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         text,
    updated_at         timestamptz,
    updated_by         text,
    deleted_at         timestamptz
);
CREATE UNIQUE INDEX uq_reminder_rule ON reminder_rule (organisation_id, kind, COALESCE(category_id, '00000000-0000-0000-0000-000000000000'))
    WHERE deleted_at IS NULL;

-- an asset date field may be tracked (insurance, roadworthy, warranty, licence, calibration)
ALTER TABLE field_definition ADD COLUMN tracked boolean NOT NULL DEFAULT false;

-- ---- row-level security

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['notification_settings', 'notification', 'delivery', 'notification_preference', 'sms_consent',
                             'tracked_date', 'reminder_rule']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        -- the catalogue is the platform's
        GRANT SELECT ON notification_type, notification_template TO asset_app;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON notification_type, notification_template FROM asset_app;
    END IF;
END
$$;

-- The worker and the nightly jobs run with no signed-in person: these functions, owned by the migration role, answer
-- only organisation ids (the V34 pattern); each organisation is then bound and worked on under row-level security.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY outbox_scan ON delivery FOR SELECT TO %I USING (true)', current_user);
        EXECUTE format('CREATE POLICY digest_scan ON notification FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION notification_orgs_due(due_at timestamptz) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM delivery
WHERE status IN ('QUEUED', 'HELD_QUIET') AND deleted_at IS NULL AND next_attempt_at <= due_at
$$;

CREATE FUNCTION notification_orgs_with_digest() RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM notification WHERE digest_pending AND deleted_at IS NULL
$$;

-- every active organisation: the nightly reminder job refreshes and reminds the tracked dates of each
CREATE FUNCTION notification_active_orgs() RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT id FROM organisation WHERE status = 'ACTIVE' AND deleted_at IS NULL
$$;

-- a provider's delivery report names its message id only: which organisation's delivery it is
CREATE FUNCTION delivery_find(p_provider text, p_provider_id text)
    RETURNS TABLE (organisation_id uuid, delivery_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT organisation_id, id FROM delivery WHERE provider = p_provider AND provider_id = p_provider_id AND deleted_at IS NULL LIMIT 1
$$;

REVOKE ALL ON FUNCTION notification_orgs_due(timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION delivery_find(text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION notification_orgs_with_digest() FROM PUBLIC;
REVOKE ALL ON FUNCTION notification_active_orgs() FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION notification_orgs_due(timestamptz) TO asset_app;
        GRANT EXECUTE ON FUNCTION notification_orgs_with_digest() TO asset_app;
        GRANT EXECUTE ON FUNCTION notification_active_orgs() TO asset_app;
        GRANT EXECUTE ON FUNCTION delivery_find(text, text) TO asset_app;
    END IF;
END
$$;

-- ---- permissions

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'NOTIFICATION_SETTINGS', 'Set the sender name, reply-to, quiet hours and see the delivery log'),
    (gen_random_uuid(), 'REMINDER_MANAGE', 'Set reminder rules and record renewals of tracked dates');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'NOTIFICATION_SETTINGS'), ('ADMIN', 'NOTIFICATION_SETTINGS'),
    ('OWNER', 'REMINDER_MANAGE'), ('ADMIN', 'REMINDER_MANAGE'), ('ASSET_MANAGER', 'REMINDER_MANAGE')
) AS r (role_code, permission_code);
