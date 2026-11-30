-- Phase 3: full data exports. One row per export asked for: the organisation's data as CSV files, and its files
-- (photos, documents) when asked, in one ZIP kept in private storage under org/<id>/exports/ and downloaded through a
-- short-lived link. The export is built in the background after the request; the row says how it went.

CREATE TABLE data_export (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    status                     text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    include_media              boolean NOT NULL DEFAULT true,
    -- what the requester may see beyond the register: the audit log (AUDIT_VIEW) and the members (USER_MANAGE)
    include_audit              boolean NOT NULL DEFAULT false,
    include_members            boolean NOT NULL DEFAULT false,
    requested_by_membership_id uuid,
    started_at                 timestamptz,
    finished_at                timestamptz,
    storage_key                text CHECK (storage_key IS NULL OR storage_key LIKE 'org/' || organisation_id::text || '/exports/%'),
    size_bytes                 bigint CHECK (size_bytes IS NULL OR size_bytes >= 0),
    tables                     integer,
    files                      integer,
    error                      text CHECK (error IS NULL OR length(error) <= 500),
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_data_export_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_data_export_requester FOREIGN KEY (organisation_id, requested_by_membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT ck_data_export_done CHECK (status <> 'DONE' OR storage_key IS NOT NULL)
);
-- one export at a time per organisation
CREATE UNIQUE INDEX uq_data_export_running ON data_export (organisation_id) WHERE status IN ('QUEUED', 'RUNNING');

ALTER TABLE data_export ENABLE ROW LEVEL SECURITY;
ALTER TABLE data_export FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON data_export USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());
