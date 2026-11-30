-- Phase 3: asset exits (basic). An asset leaves the register by sale, donation, scrapping, destruction, loss,
-- theft or return to its lessor: requested with evidence, approved by the approval rules (subject EXIT), then
-- completed, which disposes of the asset (DISPOSED, final) and retires its code. Full disposal finance comes in
-- Phase 7.

CREATE TABLE asset_exit (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    -- EX-2026-00001, per organisation
    number                     text NOT NULL,
    asset_id                   uuid NOT NULL,
    exit_type                  text NOT NULL CHECK (exit_type IN ('SOLD', 'DONATED', 'SCRAPPED', 'DESTROYED', 'LOST', 'STOLEN',
                                                                  'RETURNED_TO_LESSOR')),
    status                     text NOT NULL DEFAULT 'PENDING_APPROVAL'
                                   CHECK (status IN ('PENDING_APPROVAL', 'COMPLETED', 'REJECTED', 'CANCELLED')),
    reason                     text NOT NULL CHECK (length(reason) BETWEEN 1 AND 2000),
    exit_date                  date NOT NULL,
    proceeds                   numeric(14, 2) CHECK (proceeds >= 0),
    currency                   text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    -- buyer, recipient, recycler, lessor; the police or insurer for a loss or theft
    counterparty               text CHECK (counterparty IS NULL OR length(counterparty) <= 200),
    -- receipt, donation letter, police report or certificate number
    reference                  text CHECK (reference IS NULL OR length(reference) <= 100),
    book_value                 numeric(14, 2),
    requested_by_membership_id uuid NOT NULL,
    request_event_id           uuid NOT NULL,
    decided_at                 timestamptz,
    decision_note              text CHECK (decision_note IS NULL OR length(decision_note) <= 1000),
    disposed_event_id          uuid,
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_asset_exit_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_asset_exit_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_asset_exit_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_asset_exit_requested_by FOREIGN KEY (organisation_id, requested_by_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT ck_asset_exit_completed CHECK ((status = 'COMPLETED') = (disposed_event_id IS NOT NULL))
);
-- one exit in progress per asset
CREATE UNIQUE INDEX uq_asset_exit_open ON asset_exit (asset_id) WHERE status = 'PENDING_APPROVAL' AND deleted_at IS NULL;
CREATE INDEX ix_asset_exit_status ON asset_exit (organisation_id, status, created_at);

ALTER TABLE asset_exit ENABLE ROW LEVEL SECURITY;
ALTER TABLE asset_exit FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON asset_exit USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
