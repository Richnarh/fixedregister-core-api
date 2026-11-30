-- Phase 3: stock-take on the web.
--
-- A stock-take counts one branch, all of it or some of its locations (each with the rooms below it). Starting it
-- snapshots the assets expected there (stocktake_variance, one line per asset; the spec's variance table holds every
-- line, found ones too). Scans and ticks (stocktake_scan) mark lines found, found in the wrong location, or add
-- unexpected ones. Ending the count turns what was not found into missing; every difference must then be reconciled
-- (marked missing, relocated, found or ignored with a reason) before the stock-take closes. While open it holds its
-- assets: they are not moved, disposed of or edited elsewhere.

CREATE TABLE stocktake (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    -- ST-2026-00001, per organisation
    number                   text NOT NULL,
    name                     text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    branch_id                uuid NOT NULL,
    status                   text NOT NULL DEFAULT 'DRAFT'
                                 CHECK (status IN ('DRAFT', 'COUNTING', 'RECONCILING', 'CLOSED', 'CANCELLED')),
    note                     text CHECK (note IS NULL OR length(note) <= 1000),
    started_at               timestamptz,
    started_by_membership_id uuid,
    counted_at               timestamptz,
    closed_at                timestamptz,
    closed_by_membership_id  uuid,
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_stocktake_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_stocktake_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_stocktake_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id)
);
-- one open count per branch, so two counts never fight over an asset
CREATE UNIQUE INDEX uq_stocktake_open_branch ON stocktake (branch_id)
    WHERE status IN ('COUNTING', 'RECONCILING') AND deleted_at IS NULL;
CREATE INDEX ix_stocktake_org ON stocktake (organisation_id, status, created_at);

-- the locations counted (each with everything below it); none means the whole branch
CREATE TABLE stocktake_scope (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    stocktake_id    uuid NOT NULL,
    branch_id       uuid NOT NULL,
    location_id     uuid NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_stocktake_scope UNIQUE (stocktake_id, location_id),
    CONSTRAINT fk_stocktake_scope_stocktake FOREIGN KEY (organisation_id, stocktake_id) REFERENCES stocktake (organisation_id, id),
    CONSTRAINT fk_stocktake_scope_location FOREIGN KEY (organisation_id, branch_id, location_id)
        REFERENCES location (organisation_id, branch_id, id)
);

-- one line per asset: expected at the start, or unexpected when scanned
CREATE TABLE stocktake_variance (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    stocktake_id              uuid NOT NULL,
    asset_id                  uuid NOT NULL,
    expected                  boolean NOT NULL,
    expected_location_id      uuid,
    -- the asset's status at the start (a MISSING asset found is a find)
    expected_status           text,
    found_location_id         uuid,
    result                    text NOT NULL DEFAULT 'PENDING'
                                  CHECK (result IN ('PENDING', 'FOUND', 'WRONG_LOCATION', 'UNEXPECTED', 'MISSING')),
    first_scanned_at          timestamptz,
    resolution                text CHECK (resolution IN ('MARK_MISSING', 'RELOCATE', 'MARK_FOUND', 'IGNORE')),
    resolution_note           text CHECK (resolution_note IS NULL OR length(resolution_note) <= 1000),
    resolved_by_membership_id uuid,
    resolved_at               timestamptz,
    event_id                  uuid,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_stocktake_line UNIQUE (stocktake_id, asset_id),
    CONSTRAINT fk_stocktake_line_stocktake FOREIGN KEY (organisation_id, stocktake_id) REFERENCES stocktake (organisation_id, id),
    CONSTRAINT fk_stocktake_line_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_stocktake_line_result ON stocktake_variance (stocktake_id, result);
CREATE INDEX ix_stocktake_line_asset ON stocktake_variance (organisation_id, asset_id);

-- every scan or tick as it came in; client_id makes a resent batch harmless
CREATE TABLE stocktake_scan (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    stocktake_id             uuid NOT NULL,
    client_id                text NOT NULL CHECK (length(client_id) BETWEEN 1 AND 64),
    method                   text NOT NULL CHECK (method IN ('SCAN', 'TICK')),
    code                     text CHECK (code IS NULL OR length(code) <= 120),
    asset_id                 uuid,
    location_id              uuid,
    outcome                  text NOT NULL CHECK (outcome IN ('FOUND', 'WRONG_LOCATION', 'UNEXPECTED', 'REPEAT', 'UNKNOWN_CODE')),
    scanned_at               timestamptz NOT NULL,
    scanned_by_membership_id uuid,
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_stocktake_scan_client UNIQUE (stocktake_id, client_id),
    CONSTRAINT fk_stocktake_scan_stocktake FOREIGN KEY (organisation_id, stocktake_id) REFERENCES stocktake (organisation_id, id)
);
CREATE INDEX ix_stocktake_scan ON stocktake_scan (stocktake_id, scanned_at);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['stocktake', 'stocktake_scope', 'stocktake_variance', 'stocktake_scan']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;
