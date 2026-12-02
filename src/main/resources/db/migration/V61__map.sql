-- Phase 9 shared block: the map view. Branches and locations already carry a point (gps_lat, gps_lng); assets get
-- their last known position here, and map features (land parcels, sites, towers, outlets, zones) carry a GeoJSON
-- point or polygon with its bounding box, centre and area, so a map viewport is a plain range query.

CREATE TABLE asset_position (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    asset_id                  uuid NOT NULL,
    lat                       numeric(9, 6) NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng                       numeric(9, 6) NOT NULL CHECK (lng BETWEEN -180 AND 180),
    accuracy_m                numeric(8, 1) CHECK (accuracy_m IS NULL OR accuracy_m >= 0),
    -- MANUAL (set on the map or the form), SCAN (a scan with the phone's position), IMPORT
    source                    text NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'SCAN', 'IMPORT')),
    recorded_at               timestamptz NOT NULL,
    recorded_by_membership_id uuid,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_asset_position UNIQUE (organisation_id, asset_id),
    CONSTRAINT fk_asset_position_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_asset_position_box ON asset_position (organisation_id, lat, lng);

CREATE TABLE map_feature (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    kind            text NOT NULL CHECK (kind IN ('PARCEL', 'SITE', 'TOWER', 'OUTLET', 'ZONE', 'OTHER')),
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    -- a parcel or site number, a tower id
    reference       text CHECK (reference IS NULL OR length(reference) <= 80),
    branch_id       uuid NOT NULL,
    sector_code     text,
    asset_id        uuid,
    location_id     uuid,
    -- GeoJSON geometry: {"type": "Point", "coordinates": [lng, lat]} or {"type": "Polygon", "coordinates": [[[lng, lat], ...]]}
    geometry        jsonb NOT NULL CHECK (jsonb_typeof(geometry) = 'object'),
    min_lat         numeric(9, 6) NOT NULL,
    min_lng         numeric(9, 6) NOT NULL,
    max_lat         numeric(9, 6) NOT NULL,
    max_lng         numeric(9, 6) NOT NULL,
    centre_lat      numeric(9, 6) NOT NULL,
    centre_lng      numeric(9, 6) NOT NULL,
    area_m2         numeric(16, 2) CHECK (area_m2 IS NULL OR area_m2 >= 0),
    note            text CHECK (note IS NULL OR length(note) <= 1000),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_map_feature_org_id UNIQUE (organisation_id, id),
    CONSTRAINT ck_map_feature_box CHECK (min_lat <= max_lat AND min_lng <= max_lng),
    CONSTRAINT fk_map_feature_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_map_feature_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_map_feature_location FOREIGN KEY (organisation_id, location_id) REFERENCES location (organisation_id, id)
);
CREATE INDEX ix_map_feature_box ON map_feature (organisation_id, min_lat, max_lat, min_lng, max_lng) WHERE deleted_at IS NULL;

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['asset_position', 'map_feature']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'MAP_MANAGE', 'Draw and change map features (parcels, sites, towers, outlets)');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES ('OWNER', 'MAP_MANAGE'), ('ADMIN', 'MAP_MANAGE'), ('ASSET_MANAGER', 'MAP_MANAGE')) AS r (role_code, permission_code);
