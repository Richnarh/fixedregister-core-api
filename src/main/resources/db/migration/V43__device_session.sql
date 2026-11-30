-- A device's sign-in session (its refresh-token family, the access token's sid). Revoking the device ends that
-- session: its refresh tokens are revoked and its access tokens are refused at once, with or without X-Device-Id.
-- One device per session; a device moves to a new session only once its old one has ended (it signed in again).

ALTER TABLE device ADD COLUMN session_id uuid;
CREATE INDEX ix_device_session ON device (session_id) WHERE session_id IS NOT NULL;

-- The sessions of revoked devices. Not a tenant table (like refresh_token): a session can move to another
-- organisation (switch organisation), and every request, in any organisation, checks its own session here. It holds
-- only ids, no organisation data.
CREATE TABLE revoked_session (
    session_id      uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    device_id       uuid NOT NULL,
    revoked_at      timestamptz NOT NULL DEFAULT now(),
    revoked_by      text
);
