-- Invitations say which branch scope the new membership gets: ALL, or SELECTED (the home branch's subtree plus
-- branch_ids). Every extra branch must be in the same organisation; that is checked by the service, since an array
-- cannot carry a foreign key.
ALTER TABLE invitation
    ADD COLUMN branch_scope text NOT NULL DEFAULT 'SELECTED' CHECK (branch_scope IN ('ALL', 'SELECTED')),
    ADD COLUMN full_name text;

-- at most one open invitation per email in an organisation; a new one replaces the previous
CREATE UNIQUE INDEX uq_invitation_open ON invitation (organisation_id, email)
    WHERE accepted_at IS NULL AND revoked_at IS NULL;
