-- Phase 2 carry-over: an invitation may limit the new member to some sectors, as a member's own setting does
-- (V28). sector_codes is checked by the service against the organisation's enabled sectors; at acceptance a sector
-- disabled since is left out.

ALTER TABLE invitation
    ADD COLUMN sector_scope text NOT NULL DEFAULT 'ALL' CHECK (sector_scope IN ('ALL', 'SELECTED')),
    ADD COLUMN sector_codes text[] NOT NULL DEFAULT '{}',
    ADD CONSTRAINT ck_invitation_sectors CHECK (sector_scope = 'SELECTED' OR cardinality(sector_codes) = 0);
