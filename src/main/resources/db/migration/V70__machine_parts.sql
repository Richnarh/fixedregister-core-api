-- Phase 9, the Manufacturing pack's parts by machine (PARTS_BY_MACHINE): a machine's parts list, what it is built
-- with and what it uses (a drive belt, two bearings), each line one part of the stores' catalogue (Phase 7) with the
-- quantity fitted and where it goes. The machine's page shows each line with its stock in the stores in reach and how
-- many were issued to the machine's work orders; a part's page lists the machines that use it.

CREATE TABLE machine_part (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    part_id         uuid NOT NULL,
    quantity        numeric(14, 3) NOT NULL DEFAULT 1 CHECK (quantity > 0),
    position        text CHECK (position IS NULL OR length(position) <= 80),
    note            text CHECK (note IS NULL OR length(note) <= 500),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_machine_part_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_machine_part_part FOREIGN KEY (organisation_id, part_id) REFERENCES part (organisation_id, id)
);
-- a part is listed once per machine (its quantity says how many)
CREATE UNIQUE INDEX uq_machine_part ON machine_part (organisation_id, asset_id, part_id) WHERE deleted_at IS NULL;
CREATE INDEX ix_machine_part_part ON machine_part (organisation_id, part_id) WHERE deleted_at IS NULL;

ALTER TABLE machine_part ENABLE ROW LEVEL SECURITY;
ALTER TABLE machine_part FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON machine_part USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
