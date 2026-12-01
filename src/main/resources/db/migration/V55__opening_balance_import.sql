-- Phase 7 Part A: opening balances. An organisation joining mid-life imports its assets' cost, method, life and
-- accumulated depreciation to the cut-over, and its tax pools' written-down values; the first run continues from there.
-- One job per upload: checked (VALIDATED or INVALID, with its report and totals), then imported once.
CREATE TABLE opening_balance_job (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    status                    text NOT NULL CHECK (status IN ('VALIDATED', 'INVALID', 'IMPORTED')),
    file_key                  text NOT NULL,
    file_name                 text CHECK (file_name IS NULL OR length(file_name) <= 200),
    -- the last month depreciated before the platform takes over (its first day)
    cut_over                  date NOT NULL,
    asset_count               integer NOT NULL DEFAULT 0 CHECK (asset_count >= 0),
    pool_count                integer NOT NULL DEFAULT 0 CHECK (pool_count >= 0),
    error_count               integer NOT NULL DEFAULT 0 CHECK (error_count >= 0),
    -- [{"sheet": "Assets", "row": 3, "column": "cost", "message": "..."}], the first 1000
    problems                  jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(problems) = 'array'),
    total_cost                numeric(18, 2) NOT NULL DEFAULT 0,
    total_accumulated         numeric(18, 2) NOT NULL DEFAULT 0,
    -- the trial balance figures the accountant entered, the totals must match (or the difference is accepted)
    trial_cost                numeric(18, 2),
    trial_accumulated         numeric(18, 2),
    mismatch_note             text CHECK (mismatch_note IS NULL OR length(mismatch_note) <= 2000),
    imported_count            integer NOT NULL DEFAULT 0 CHECK (imported_count >= 0),
    uploaded_by               uuid,
    validated_at              timestamptz,
    imported_at               timestamptz,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_opening_balance_job_org_id UNIQUE (organisation_id, id)
);
CREATE INDEX ix_opening_balance_job_created ON opening_balance_job (organisation_id, created_at DESC);

ALTER TABLE opening_balance_job ENABLE ROW LEVEL SECURITY;
ALTER TABLE opening_balance_job FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON opening_balance_job USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
