-- Phase 2: sector-limited roles and the sector switcher.
--
-- A member reaches every sector of the organisation (sector_scope ALL, the default) or only those listed in
-- membership_sector (SELECTED): categories, fields, assets, codes, imports, labels and scans of any other sector do
-- not exist for them (404). The Owner always reaches every sector. active_sector_code is the sector the person works
-- in (the switcher); NULL is the All sectors view. Like last_active_branch_id it is a view setting, not access.

ALTER TABLE membership
    ADD COLUMN sector_scope       text NOT NULL DEFAULT 'ALL' CHECK (sector_scope IN ('ALL', 'SELECTED')),
    ADD COLUMN active_sector_code text;

CREATE TABLE membership_sector (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    membership_id   uuid NOT NULL,
    sector_code     text NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_membership_sector UNIQUE (membership_id, sector_code),
    CONSTRAINT fk_membership_sector_member FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_membership_sector_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code)
);

ALTER TABLE membership_sector ENABLE ROW LEVEL SECURITY;
ALTER TABLE membership_sector FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON membership_sector USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
