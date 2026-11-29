-- Phase 2: required-evidence rules.
--
-- A rule says which evidence an event of the asset ledger needs: at least min_count locked files of a kind (or of any
-- kind) attached to the event. It applies to the whole organisation, one sector, or one category and the categories
-- below it. Evidence is never forced at the moment the event happens (a photo is often taken after registering);
-- the asset's evidence status shows which events still miss it.

CREATE TABLE evidence_rule (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- NULL: every sector
    sector_code     text,
    -- NULL: every category (of the sector); otherwise this category and the ones below
    category_id     uuid,
    event_type      text NOT NULL CHECK (event_type IN ('REGISTERED', 'UPDATED')),
    -- NULL: a file of any kind
    media_kind      text CHECK (media_kind IN ('PHOTO', 'VIDEO', 'DOCUMENT')),
    min_count       integer NOT NULL DEFAULT 1 CHECK (min_count BETWEEN 1 AND 10),
    description     text CHECK (description IS NULL OR length(description) <= 200),
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_evidence_rule_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_evidence_rule_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code),
    -- a category rule names its category's sector too
    CONSTRAINT fk_evidence_rule_category FOREIGN KEY (organisation_id, sector_code, category_id)
        REFERENCES asset_category (organisation_id, sector_code, id),
    CONSTRAINT ck_evidence_rule_category_sector CHECK (category_id IS NULL OR sector_code IS NOT NULL)
);
CREATE INDEX ix_evidence_rule_org ON evidence_rule (organisation_id) WHERE active AND deleted_at IS NULL;

ALTER TABLE evidence_rule ENABLE ROW LEVEL SECURITY;
ALTER TABLE evidence_rule FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON evidence_rule USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
