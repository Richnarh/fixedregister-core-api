-- Phase 2: media. Photos, short videos and documents, uploaded straight to object storage with a pre-signed ticket
-- and confirmed by the API (key prefix, size, type by the file's first bytes, SHA-256 checksum) before a row exists.
--
-- A file starts unattached, seen only by the person who uploaded it. Another module (the asset register) attaches it
-- to one of its records (an asset, an asset event) after checking that record is within reach; from then on the
-- record's reach decides who sees it. A locked file (evidence) can no longer be changed, moved or deleted.

CREATE TABLE media (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    kind            text NOT NULL CHECK (kind IN ('PHOTO', 'VIDEO', 'DOCUMENT')),
    content_type    text NOT NULL,
    size_bytes      bigint NOT NULL CHECK (size_bytes > 0),
    sha256          text NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    -- the confirmed object: always under the organisation's media prefix, never an upload (incoming/) key
    storage_key     text NOT NULL,
    file_name       text CHECK (file_name IS NULL OR length(file_name) BETWEEN 1 AND 200),
    caption         text CHECK (caption IS NULL OR length(caption) <= 500),
    uploaded_by     uuid NOT NULL,
    target_type     text CHECK (target_type IN ('asset', 'asset_event')),
    target_id       uuid,
    attached_at     timestamptz,
    locked          boolean NOT NULL DEFAULT false,
    locked_at       timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_media_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_media_storage_key UNIQUE (storage_key),
    CONSTRAINT ck_media_key CHECK (storage_key LIKE 'org/' || organisation_id::text || '/media/%'
                                   AND position('/incoming/' IN storage_key) = 0),
    CONSTRAINT ck_media_target CHECK ((target_type IS NULL) = (target_id IS NULL)
                                      AND (target_id IS NULL) = (attached_at IS NULL)),
    -- only attached files are locked, and a lock has its time
    CONSTRAINT ck_media_locked CHECK (NOT locked OR target_id IS NOT NULL),
    CONSTRAINT ck_media_locked_at CHECK (locked = (locked_at IS NOT NULL))
);
CREATE INDEX ix_media_target ON media (organisation_id, target_type, target_id) WHERE target_id IS NOT NULL;
CREATE INDEX ix_media_unattached ON media (organisation_id, uploaded_by) WHERE target_id IS NULL;

ALTER TABLE media ENABLE ROW LEVEL SECURITY;
ALTER TABLE media FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON media USING (organisation_id = app_current_org())
    WITH CHECK (organisation_id = app_current_org());

-- Evidence stays as it was: once locked, a row is never updated or deleted, whatever the application does.
CREATE FUNCTION media_locked_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.locked THEN
        RAISE EXCEPTION 'media % is locked', OLD.id USING ERRCODE = 'check_violation', CONSTRAINT = 'ck_media_locked_guard';
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END
$$;
CREATE TRIGGER media_locked_guard BEFORE UPDATE OR DELETE ON media FOR EACH ROW EXECUTE FUNCTION media_locked_guard();
