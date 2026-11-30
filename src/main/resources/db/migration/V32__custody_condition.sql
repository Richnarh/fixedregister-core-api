-- Phase 3: custody, condition and damage.
--
-- custody_assignment holds both ways an asset goes to a member: an ASSIGNMENT (kept until returned) and a CHECKOUT
-- (a loan with a due date). At most one is open per asset. The custodian acknowledges it from their own account; a
-- signature captured at hand-over is a locked file on the ASSIGNED / CHECKED_OUT event.
--
-- The age band of an asset comes from its date in service and its useful life (its own, else its category's).
--
-- Evidence rules may now name the workflow events (assignments, damage reports, exits ...): the API lists which.

ALTER TABLE asset_category ADD COLUMN useful_life_months integer CHECK (useful_life_months BETWEEN 1 AND 1200);
ALTER TABLE asset ADD COLUMN in_service_date date;
ALTER TABLE asset ADD COLUMN useful_life_months integer CHECK (useful_life_months BETWEEN 1 AND 1200);

ALTER TABLE evidence_rule DROP CONSTRAINT evidence_rule_event_type_check;
ALTER TABLE evidence_rule ADD CONSTRAINT evidence_rule_event_type_check CHECK (event_type ~ '^[A-Z][A-Z_]{2,39}$');

CREATE TABLE custody_assignment (
    id                            uuid PRIMARY KEY,
    organisation_id               uuid NOT NULL REFERENCES organisation (id),
    asset_id                      uuid NOT NULL,
    membership_id                 uuid NOT NULL,
    kind                          text NOT NULL CHECK (kind IN ('ASSIGNMENT', 'CHECKOUT')),
    out_at                        timestamptz NOT NULL,
    due_at                        timestamptz,
    out_event_id                  uuid NOT NULL,
    out_condition                 text CHECK (out_condition IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    out_note                      text CHECK (out_note IS NULL OR length(out_note) <= 1000),
    out_by_membership_id          uuid,
    acknowledged_at               timestamptz,
    returned_at                   timestamptz,
    return_event_id               uuid,
    return_condition              text CHECK (return_condition IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    return_note                   text CHECK (return_note IS NULL OR length(return_note) <= 1000),
    returned_by_membership_id     uuid,
    version                       bigint NOT NULL DEFAULT 0,
    created_at                    timestamptz NOT NULL DEFAULT now(),
    created_by                    text,
    updated_at                    timestamptz,
    updated_by                    text,
    deleted_at                    timestamptz,
    CONSTRAINT uq_custody_assignment_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_custody_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_custody_member FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_custody_out_by FOREIGN KEY (organisation_id, out_by_membership_id) REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_custody_returned_by FOREIGN KEY (organisation_id, returned_by_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT ck_custody_due CHECK ((kind = 'CHECKOUT') = (due_at IS NOT NULL)),
    CONSTRAINT ck_custody_returned CHECK ((returned_at IS NULL) = (return_event_id IS NULL))
);
-- an asset has one holder at a time
CREATE UNIQUE INDEX uq_custody_open ON custody_assignment (asset_id) WHERE returned_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_custody_member ON custody_assignment (organisation_id, membership_id) WHERE returned_at IS NULL;
CREATE INDEX ix_custody_due ON custody_assignment (organisation_id, due_at) WHERE kind = 'CHECKOUT' AND returned_at IS NULL;
CREATE INDEX ix_custody_asset ON custody_assignment (organisation_id, asset_id, out_at);

CREATE TABLE damage_report (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    asset_id                  uuid NOT NULL,
    event_id                  uuid NOT NULL,
    occurred_on               date NOT NULL,
    cause                     text NOT NULL CHECK (cause IN ('ACCIDENT', 'MISUSE', 'WEAR', 'WEATHER', 'FIRE', 'WATER', 'ELECTRICAL',
                                                             'VANDALISM', 'THEFT_ATTEMPT', 'IN_TRANSIT', 'OTHER')),
    severity                  text NOT NULL CHECK (severity IN ('MINOR', 'MODERATE', 'MAJOR', 'TOTAL_LOSS')),
    description               text NOT NULL CHECK (length(description) BETWEEN 1 AND 2000),
    cost_estimate             numeric(14, 2) CHECK (cost_estimate >= 0),
    currency                  text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    responsible_membership_id uuid,
    responsible_name          text CHECK (responsible_name IS NULL OR length(responsible_name) <= 200),
    insurance_reference       text CHECK (insurance_reference IS NULL OR length(insurance_reference) <= 100),
    status                    text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED')),
    resolution                text CHECK (resolution IN ('REPAIRED', 'CLAIMED', 'WRITTEN_OFF', 'NO_ACTION')),
    resolution_note           text CHECK (resolution_note IS NULL OR length(resolution_note) <= 1000),
    resolved_at               timestamptz,
    resolved_event_id         uuid,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_damage_report_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_damage_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_damage_responsible FOREIGN KEY (organisation_id, responsible_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT ck_damage_resolved CHECK ((status = 'RESOLVED') = (resolution IS NOT NULL AND resolved_at IS NOT NULL))
);
CREATE INDEX ix_damage_asset ON damage_report (organisation_id, asset_id, occurred_on);
CREATE INDEX ix_damage_open ON damage_report (organisation_id) WHERE status = 'OPEN' AND deleted_at IS NULL;

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['custody_assignment', 'damage_report']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;
