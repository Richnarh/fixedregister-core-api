-- Phase 9, the Mining pack's component life (COMPONENT_LIFE): which major component (an engine, a transmission, a final
-- drive: assets of the pack's Components category) is fitted to which machine, from when to when. A fitted
-- component's hours run with its machine's engine hours: its hours when fitted plus what the machine's meter has run
-- since. Taken off (a rebuild, a failure, an exchange), the hours it came off with stay on the record; a rebuilt one
-- starts again from zero.

CREATE TABLE mining_component_fit (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    component_id              uuid NOT NULL,
    machine_id                uuid NOT NULL,
    fitted_at                 timestamptz NOT NULL,
    machine_hours_at_fit      numeric(14, 2) NOT NULL CHECK (machine_hours_at_fit >= 0),
    component_hours_at_fit    numeric(14, 2) NOT NULL CHECK (component_hours_at_fit >= 0),
    removed_at                timestamptz,
    machine_hours_at_removal  numeric(14, 2) CHECK (machine_hours_at_removal >= 0),
    component_hours_at_removal numeric(14, 2) CHECK (component_hours_at_removal >= 0),
    removal_reason            text CHECK (removal_reason IN ('REBUILD', 'FAILED', 'EXCHANGE', 'SOLD', 'OTHER')),
    -- rebuilt when it came off: its next fit starts from zero hours
    rebuilt                   boolean NOT NULL DEFAULT false,
    note                      text CHECK (note IS NULL OR length(note) <= 1000),
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT ck_mining_component_fit_removal CHECK ((removed_at IS NULL) = (removal_reason IS NULL)),
    CONSTRAINT ck_mining_component_fit_dates CHECK (removed_at IS NULL OR removed_at >= fitted_at),
    CONSTRAINT ck_mining_component_fit_self CHECK (component_id <> machine_id),
    CONSTRAINT fk_mining_component_fit_component FOREIGN KEY (organisation_id, component_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_mining_component_fit_machine FOREIGN KEY (organisation_id, machine_id) REFERENCES asset (organisation_id, id)
);
-- a component is on one machine at a time
CREATE UNIQUE INDEX uq_mining_component_fit_open ON mining_component_fit (organisation_id, component_id)
    WHERE removed_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_mining_component_fit_machine ON mining_component_fit (organisation_id, machine_id) WHERE deleted_at IS NULL;
CREATE INDEX ix_mining_component_fit_component ON mining_component_fit (organisation_id, component_id, fitted_at);

ALTER TABLE mining_component_fit ENABLE ROW LEVEL SECURITY;
ALTER TABLE mining_component_fit FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON mining_component_fit USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
