-- Two-step sign-in: after the password (or Google / Apple) a person with 2FA gets a challenge; the client holds
-- an opaque token (only its hash is stored) and answers it with a code within 5 minutes.
ALTER TABLE mfa_challenge
    ADD COLUMN token_hash text,
    ADD COLUMN amr text,                     -- the first factor, e.g. pwd or google
    ADD COLUMN used_at timestamptz;
UPDATE mfa_challenge SET token_hash = id::text WHERE token_hash IS NULL;
ALTER TABLE mfa_challenge ALTER COLUMN token_hash SET NOT NULL;
CREATE UNIQUE INDEX uq_mfa_challenge_token ON mfa_challenge (token_hash);

-- the last authenticator time step used, so a code cannot be replayed within its window
ALTER TABLE mfa_factor ADD COLUMN last_used_step bigint;
