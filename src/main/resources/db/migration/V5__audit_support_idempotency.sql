-- Audit log (append-only), support grants and idempotency keys. Tenant tables (row-level security in V6).

CREATE TABLE audit_log (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    actor_type      text NOT NULL CHECK (actor_type IN ('USER', 'PLATFORM_ADMIN', 'SYSTEM')),
    actor_id        uuid,
    action          text NOT NULL,
    entity_type     text,
    entity_id       uuid,
    changes         jsonb,                 -- { field: [old, new] }
    ip              text,
    user_agent      text,
    request_id      text,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_log_org_time ON audit_log (organisation_id, occurred_at DESC);
CREATE INDEX ix_audit_log_entity ON audit_log (organisation_id, entity_type, entity_id);

CREATE TABLE support_grant (
    id                uuid PRIMARY KEY,
    organisation_id   uuid NOT NULL REFERENCES organisation (id),
    granted_by        uuid NOT NULL REFERENCES app_user (id),
    platform_admin_id uuid REFERENCES platform_admin (id),    -- null means any platform admin
    reason            text NOT NULL,
    access            text NOT NULL CHECK (access IN ('READ', 'WRITE')),
    starts_at         timestamptz NOT NULL,
    expires_at        timestamptz NOT NULL,
    revoked_at        timestamptz,
    version           bigint NOT NULL DEFAULT 0,
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        text,
    updated_at        timestamptz,
    updated_by        text,
    deleted_at        timestamptz,
    CONSTRAINT ck_support_grant_window CHECK (expires_at > starts_at
        AND expires_at <= starts_at + interval '72 hours')
);

-- Responses to POSTs that create something, replayed for a repeated Idempotency-Key; cleaned after 24 hours.
CREATE TABLE idempotency_key (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    user_id         uuid NOT NULL REFERENCES app_user (id),
    key             text NOT NULL,
    request_hash    text NOT NULL,
    status_code     integer,
    response_body   jsonb,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_idempotency_key UNIQUE (organisation_id, user_id, key)
);
CREATE INDEX ix_idempotency_key_created ON idempotency_key (created_at);
