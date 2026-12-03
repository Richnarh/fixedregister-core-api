-- Phase 9, the Banking and Finance pack's features: who holds each software licence's seats (LICENCES), and the data
-- wipe of a device that held data, with its certificate (DATA_WIPE). The IT inventory (IT_ASSETS) and the Bank of
-- Ghana CISD inventory report (CISD_REPORT) read the register.
--
--   licence_seat  a seat of a licence (an asset of the pack's Software category) given to a device or a person, from when
--                 to when; a licence's seats are its Seats field
--   data_wipe     a device's data wiped (NIST SP 800-88: clear, purge or destroy), by whom, witnessed by whom, verified or
--                 not, with its numbered certificate and its evidence (a tool's report, a photo of the shredded drive). A
--                 device holding customer or internal data cannot leave the organisation (an exit, a disposal, a transfer)
--                 before it has one.

CREATE TABLE licence_seat (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    licence_id      uuid NOT NULL,
    asset_id        uuid,
    membership_id   uuid,
    assigned_at     timestamptz NOT NULL,
    released_at     timestamptz,
    note            text CHECK (note IS NULL OR length(note) <= 500),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_licence_seat_holder CHECK ((asset_id IS NULL) <> (membership_id IS NULL)),
    CONSTRAINT ck_licence_seat_dates CHECK (released_at IS NULL OR released_at >= assigned_at),
    CONSTRAINT fk_licence_seat_licence FOREIGN KEY (organisation_id, licence_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_licence_seat_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_licence_seat_member FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id)
);
-- a device or a person holds one seat of a licence at a time
CREATE UNIQUE INDEX uq_licence_seat_asset ON licence_seat (organisation_id, licence_id, asset_id)
    WHERE asset_id IS NOT NULL AND released_at IS NULL AND deleted_at IS NULL;
CREATE UNIQUE INDEX uq_licence_seat_member ON licence_seat (organisation_id, licence_id, membership_id)
    WHERE membership_id IS NOT NULL AND released_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_licence_seat_licence ON licence_seat (organisation_id, licence_id) WHERE deleted_at IS NULL;

CREATE TABLE data_wipe (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    number          text NOT NULL CHECK (number ~ '^WIPE-[0-9]{4}-[0-9]{5,}$'),
    wiped_on        date NOT NULL,
    method          text NOT NULL CHECK (method IN ('CLEAR', 'PURGE', 'DESTROY')),
    standard        text NOT NULL DEFAULT 'NIST SP 800-88' CHECK (length(standard) BETWEEN 1 AND 80),
    tool            text CHECK (tool IS NULL OR length(tool) <= 120),
    media_serial    text CHECK (media_serial IS NULL OR length(media_serial) <= 120),
    performed_by    text NOT NULL CHECK (length(btrim(performed_by)) BETWEEN 1 AND 160),
    witnessed_by    text CHECK (witnessed_by IS NULL OR length(witnessed_by) <= 160),
    verified        boolean NOT NULL DEFAULT false,
    notes           text CHECK (notes IS NULL OR length(notes) <= 2000),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_data_wipe_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_data_wipe_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_data_wipe_asset ON data_wipe (organisation_id, asset_id) WHERE deleted_at IS NULL;

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['licence_seat', 'data_wipe']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- a wipe's evidence is a file attached to it
DO $$
DECLARE
    def text;
BEGIN
    SELECT pg_get_constraintdef(c.oid) INTO def FROM pg_constraint c
    WHERE c.conrelid = 'media'::regclass AND c.conname = 'media_target_type_check';
    IF def IS NOT NULL AND position('''data_wipe''' IN def) = 0 THEN
        EXECUTE 'ALTER TABLE media DROP CONSTRAINT media_target_type_check';
        EXECUTE 'ALTER TABLE media ADD CONSTRAINT media_target_type_check ' || replace(def, 'ARRAY[', 'ARRAY[''data_wipe''::text, ');
    END IF;
END
$$;
