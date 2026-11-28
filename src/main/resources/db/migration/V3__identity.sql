-- People, credentials, tokens and second factors. Global tables: a person can belong to several organisations,
-- so these have no row-level security and are reached only through the identity, access and platform modules.

CREATE TABLE app_user (
    id                uuid PRIMARY KEY,
    email             citext NOT NULL UNIQUE,
    email_verified_at timestamptz,
    full_name         text,
    phone_e164        text,
    phone_verified_at timestamptz,
    password_hash     text,                -- null for Google- or Apple-only accounts
    status            text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED')),
    mfa_enabled       boolean NOT NULL DEFAULT false,
    failed_logins     integer NOT NULL DEFAULT 0,
    locked_until      timestamptz,
    last_login_at     timestamptz,
    version           bigint NOT NULL DEFAULT 0,
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        text,
    updated_at        timestamptz,
    updated_by        text,
    deleted_at        timestamptz
);

CREATE TABLE user_identity (
    id               uuid PRIMARY KEY,
    user_id          uuid NOT NULL REFERENCES app_user (id),
    provider         text NOT NULL CHECK (provider IN ('PASSWORD', 'GOOGLE', 'APPLE')),
    provider_subject text NOT NULL,
    provider_email   citext,
    is_private_relay boolean NOT NULL DEFAULT false,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_user_identity_provider UNIQUE (provider, provider_subject)
);
CREATE INDEX ix_user_identity_user ON user_identity (user_id);

-- organisation_id gets its foreign key in V4, once organisation exists.
CREATE TABLE refresh_token (
    id              uuid PRIMARY KEY,
    user_id         uuid NOT NULL REFERENCES app_user (id),
    organisation_id uuid NOT NULL,
    token_hash      text NOT NULL UNIQUE,
    family_id       uuid NOT NULL,
    device_name     text,
    ip              text,
    user_agent      text,
    amr             text,
    auth_time       timestamptz NOT NULL,
    last_used_at    timestamptz,
    expires_at      timestamptz NOT NULL,
    revoked_at      timestamptz,
    replaced_by_id  uuid REFERENCES refresh_token (id),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);
CREATE INDEX ix_refresh_token_user ON refresh_token (user_id);
CREATE INDEX ix_refresh_token_family ON refresh_token (family_id);

CREATE TABLE email_token (
    id          uuid PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES app_user (id),
    purpose     text NOT NULL CHECK (purpose IN ('VERIFY', 'RESET', 'LINK')),
    token_hash  text NOT NULL UNIQUE,      -- the link
    code_hash   text,                      -- the 6-digit code
    attempts    integer NOT NULL DEFAULT 0,
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);
CREATE INDEX ix_email_token_user ON email_token (user_id, purpose);

CREATE TABLE phone_otp (
    id          uuid PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES app_user (id),
    phone_e164  text NOT NULL,
    code_hash   text NOT NULL,
    attempts    integer NOT NULL DEFAULT 0,
    expires_at  timestamptz NOT NULL,
    verified_at timestamptz,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);
CREATE INDEX ix_phone_otp_user ON phone_otp (user_id);

CREATE TABLE mfa_factor (
    id               uuid PRIMARY KEY,
    user_id          uuid NOT NULL REFERENCES app_user (id),
    type             text NOT NULL CHECK (type IN ('TOTP', 'SMS', 'EMAIL')),
    secret_encrypted bytea,                -- TOTP only, AES-256-GCM
    confirmed_at     timestamptz,
    last_used_at     timestamptz,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz
);
CREATE INDEX ix_mfa_factor_user ON mfa_factor (user_id);

CREATE TABLE recovery_code (
    id          uuid PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES app_user (id),
    code_hash   text NOT NULL,
    used_at     timestamptz,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);
CREATE INDEX ix_recovery_code_user ON recovery_code (user_id);

-- organisation_id gets its foreign key in V4. A challenge lives 5 minutes.
CREATE TABLE mfa_challenge (
    id              uuid PRIMARY KEY,
    user_id         uuid NOT NULL REFERENCES app_user (id),
    organisation_id uuid,
    expires_at      timestamptz NOT NULL,
    attempts        integer NOT NULL DEFAULT 0,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);

-- Platform staff: separate from tenant users, with their own sign-in.
CREATE TABLE platform_admin (
    id                   uuid PRIMARY KEY,
    email                citext NOT NULL UNIQUE,
    password_hash        text NOT NULL,
    mfa_secret_encrypted bytea,
    status               text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz
);
