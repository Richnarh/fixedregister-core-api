-- Phase 2: saved views of the asset list. A view is a named search (the filter as JSON, as POST /assets/search takes
-- it), with the columns to show and the sort. It belongs to the member who made it; a shared one is listed for the
-- whole organisation, which may use it but not change it. Running a view still applies the runner's own reach.

CREATE TABLE saved_view (
    id                  uuid PRIMARY KEY,
    organisation_id     uuid NOT NULL REFERENCES organisation (id),
    owner_membership_id uuid NOT NULL,
    name                text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 80),
    shared              boolean NOT NULL DEFAULT false,
    filters             jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(filters) = 'object'),
    columns             jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(columns) = 'array'),
    sort                text,
    descending          boolean NOT NULL DEFAULT false,
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz,
    CONSTRAINT uq_saved_view_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_saved_view_owner FOREIGN KEY (organisation_id, owner_membership_id) REFERENCES membership (organisation_id, id)
);
-- one name per owner (removed views free their name)
CREATE UNIQUE INDEX uq_saved_view_name ON saved_view (organisation_id, owner_membership_id, lower(btrim(name)))
    WHERE deleted_at IS NULL;
CREATE INDEX ix_saved_view_shared ON saved_view (organisation_id) WHERE shared AND deleted_at IS NULL;

ALTER TABLE saved_view ENABLE ROW LEVEL SECURITY;
ALTER TABLE saved_view FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON saved_view USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
