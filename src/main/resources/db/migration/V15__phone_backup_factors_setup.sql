-- Phone verification, SMS and email backup factors, work email for Apple relay users, setup progress
-- (Phase 2 carry-over item 9). Global identity tables: no row-level security, like V3.

-- Apple private-relay users give a work email; once verified, notices and email codes go there instead.
ALTER TABLE app_user
    ADD COLUMN notification_email             citext,
    ADD COLUMN notification_email_verified_at timestamptz,
    -- the person's own steps of the setup wizard that they skipped: {"skipped": ["phone", ...]}
    ADD COLUMN setup_progress                 jsonb NOT NULL DEFAULT '{}'::jsonb;

-- The work-email code is an email token too; it carries the address it confirms.
ALTER TABLE email_token DROP CONSTRAINT email_token_purpose_check;
ALTER TABLE email_token ADD CONSTRAINT email_token_purpose_check CHECK (purpose IN ('VERIFY', 'RESET', 'LINK', 'WORK_EMAIL'));
ALTER TABLE email_token ADD COLUMN email citext;
CREATE INDEX ix_email_token_created ON email_token (user_id, purpose, created_at);

CREATE INDEX ix_phone_otp_created ON phone_otp (user_id, created_at);

-- One-time codes of the SMS and email factors: to confirm a new factor (ENROL) or to answer a sign-in challenge
-- (SIGN_IN, tied to that challenge). 6 digits, 5 minutes, 5 attempts; only the hash is stored. Rows outlive their
-- factor (factor_id becomes null), so deleting a pending factor cannot reset the send limits, which count by
-- person, channel and purpose.
CREATE TABLE mfa_code (
    id           uuid PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES app_user (id),
    factor_id    uuid REFERENCES mfa_factor (id) ON DELETE SET NULL,
    channel      text NOT NULL CHECK (channel IN ('SMS', 'EMAIL')),
    challenge_id uuid REFERENCES mfa_challenge (id) ON DELETE CASCADE,
    purpose      text NOT NULL CHECK (purpose IN ('ENROL', 'SIGN_IN')),
    code_hash    text NOT NULL,
    attempts     integer NOT NULL DEFAULT 0,
    expires_at   timestamptz NOT NULL,
    used_at      timestamptz,
    version      bigint NOT NULL DEFAULT 0,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   text,
    updated_at   timestamptz,
    updated_by   text,
    deleted_at   timestamptz
);
CREATE INDEX ix_mfa_code_user ON mfa_code (user_id, channel, purpose, created_at);
CREATE INDEX ix_mfa_code_factor ON mfa_code (factor_id, purpose, created_at);
CREATE INDEX ix_mfa_code_challenge ON mfa_code (challenge_id);
