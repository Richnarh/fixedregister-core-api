-- Phase 2: locations under branches, of four types: SITE > BUILDING > FLOOR > ROOM.
--
-- Each branch has its own location tree. `path` is an ltree of location labels from the branch's top location
-- (l1, l1.l7, ...), so it does not change when the branch itself moves in the branch tree. A child is always of a
-- later type than its parent (a site may hold rooms directly, a room holds nothing), so a tree is at most four deep.
-- A location never changes branch: assets placed in it would otherwise move branch with it.

CREATE TABLE location (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    branch_id       uuid NOT NULL,
    parent_id       uuid,
    -- short tree label from the organisation's counter: l1, l2 and so on
    label           text NOT NULL CHECK (label ~ '^l[0-9]+$'),
    path            ltree NOT NULL,
    depth           integer NOT NULL CHECK (depth BETWEEN 1 AND 4),
    type            text NOT NULL CHECK (type IN ('SITE', 'BUILDING', 'FLOOR', 'ROOM')),
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    code            text CHECK (code IS NULL OR length(code) BETWEEN 1 AND 40),
    -- Ghana Post GPS digital address, e.g. GA-183-8164
    digital_address text CHECK (digital_address IS NULL OR digital_address ~ '^[A-Z]{2}-[0-9]{3,4}-[0-9]{4}$'),
    gps_lat         numeric(9, 6) CHECK (gps_lat BETWEEN -90 AND 90),
    gps_lng         numeric(9, 6) CHECK (gps_lng BETWEEN -180 AND 180),
    notes           text CHECK (notes IS NULL OR length(notes) <= 1000),
    status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    closed_at       timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    -- the asset register points at (organisation_id, location_id)
    CONSTRAINT uq_location_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_location_label UNIQUE (organisation_id, label),
    CONSTRAINT uq_location_path UNIQUE (organisation_id, branch_id, path),
    CONSTRAINT fk_location_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    -- a parent in the same organisation and the same branch
    CONSTRAINT uq_location_org_branch_id UNIQUE (organisation_id, branch_id, id),
    CONSTRAINT fk_location_parent FOREIGN KEY (organisation_id, branch_id, parent_id)
        REFERENCES location (organisation_id, branch_id, id),
    CONSTRAINT ck_location_gps_pair CHECK ((gps_lat IS NULL) = (gps_lng IS NULL)),
    CONSTRAINT ck_location_closed CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL))
);
-- codes are unique in the organisation, whatever their case
CREATE UNIQUE INDEX uq_location_code ON location (organisation_id, lower(code)) WHERE code IS NOT NULL;
-- (organisation_id, branch_id) lookups use uq_location_path; children and the parent foreign key use this
CREATE INDEX ix_location_parent ON location (organisation_id, parent_id) WHERE parent_id IS NOT NULL;
CREATE INDEX ix_location_path ON location USING gist (path);

ALTER TABLE location ENABLE ROW LEVEL SECURITY;
ALTER TABLE location FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON location USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'LOCATION_MANAGE', 'Add and edit sites, buildings, floors and rooms');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, 'LOCATION_MANAGE'
FROM (VALUES ('OWNER'), ('ADMIN'), ('ASSET_MANAGER')) AS r (role_code);
