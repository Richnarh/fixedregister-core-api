-- Nonces for Google and Apple sign-in (Phase 2 carry-over item 10). The client asks for one, passes it to the
-- provider, and the ID token must carry it back: an ID token taken from elsewhere (another app, a log) is useless
-- without a nonce this API issued in the last 10 minutes, and each nonce works once. The nonce is also bound to the
-- client that asked for it (an HttpOnly cookie holds a binding secret), so a captured request cannot be finished
-- elsewhere. A global table; only hashes are stored.
CREATE TABLE oauth_nonce (
    id         uuid PRIMARY KEY,
    nonce_hash text NOT NULL UNIQUE,
    binding_hash text NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    version    bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by text,
    updated_at timestamptz,
    updated_by text,
    deleted_at timestamptz
);
CREATE INDEX ix_oauth_nonce_expires ON oauth_nonce (expires_at);
