-- Phase 2: importing assets from Excel.
--
-- An import is two steps. The upload is checked in full and becomes an import_job with its report: VALIDATED (every
-- row fits) or INVALID (the errors are in import_row_error, row by row and column by column). A VALIDATED job is then
-- committed: the file is read and checked again (the register may have changed since) and every row is registered in
-- one transaction, all or nothing (IMPORTED), or the job goes back to INVALID with the new errors.

CREATE TABLE import_job (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    sector_code     text NOT NULL,
    -- the confirmed upload (org/<id>/imports/...), read again at commit
    file_key        text NOT NULL,
    file_name       text,
    status          text NOT NULL CHECK (status IN ('VALIDATED', 'INVALID', 'IMPORTED')),
    row_count       integer NOT NULL DEFAULT 0 CHECK (row_count >= 0),
    error_count     integer NOT NULL DEFAULT 0 CHECK (error_count >= 0),
    imported_count  integer NOT NULL DEFAULT 0 CHECK (imported_count >= 0),
    uploaded_by     uuid,
    validated_at    timestamptz,
    imported_at     timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_import_job_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_import_job_sector FOREIGN KEY (organisation_id, sector_code)
        REFERENCES organisation_sector (organisation_id, sector_code)
);
CREATE INDEX ix_import_job_created ON import_job (organisation_id, created_at DESC);

CREATE TABLE import_row_error (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    import_job_id   uuid NOT NULL,
    -- the spreadsheet's row number (data starts on row 3, under the two header rows); 0 for the file as a whole
    row_number      integer NOT NULL CHECK (row_number >= 0),
    -- the column's key (name, category, f.serial_number ...); NULL for the whole row
    column_key      text,
    message         text NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_import_row_error_job FOREIGN KEY (organisation_id, import_job_id) REFERENCES import_job (organisation_id, id)
);
CREATE INDEX ix_import_row_error_job ON import_row_error (import_job_id, row_number);

-- an imported row claims its code before its asset row is written (one statement fewer per row); the reference is
-- still checked, at commit
ALTER TABLE asset_code_alias DROP CONSTRAINT fk_asset_code_alias_asset;
ALTER TABLE asset_code_alias ADD CONSTRAINT fk_asset_code_alias_asset FOREIGN KEY (organisation_id, asset_id)
    REFERENCES asset (organisation_id, id) DEFERRABLE INITIALLY DEFERRED;

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['import_job', 'import_row_error']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;
