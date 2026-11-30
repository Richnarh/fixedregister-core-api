-- Phase 4 part B: the mobile sync API. A device registers for one membership, downloads the data it may see, then
-- only what changed (/sync/changes), and pushes what was recorded offline (/sync/push). The app itself is Phase 5.
--
-- The change feed. Every syncable table gets change_seq (one database sequence) and change_txid (the writing
-- transaction), set by a trigger on every insert and update; a soft delete is an update. Hard deletes leave a row in
-- sync_tombstone. A reader takes rows in (change_txid, change_seq) order and only those of transactions older than the
-- oldest one still running (pg_snapshot_xmin), so a slow transaction holding a lower number is never skipped.

CREATE SEQUENCE sync_change_seq;

-- SECURITY DEFINER: the platform role updates organisation columns it holds no sequence right for
CREATE FUNCTION sync_mark_change() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
    NEW.change_seq := nextval('sync_change_seq');
    NEW.change_txid := txid_current();
    RETURN NEW;
END
$$;

-- a hard-deleted row of a syncable table: the device is told to drop it
CREATE TABLE sync_tombstone (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    entity          text NOT NULL,
    entity_id       uuid NOT NULL,
    change_seq      bigint NOT NULL DEFAULT nextval('sync_change_seq'),
    change_txid     bigint NOT NULL DEFAULT txid_current(),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);
CREATE INDEX ix_sync_tombstone_feed ON sync_tombstone (organisation_id, change_txid, change_seq);

CREATE FUNCTION sync_mark_delete() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
    INSERT INTO sync_tombstone (organisation_id, entity, entity_id) VALUES (OLD.organisation_id, TG_ARGV[0], OLD.id);
    RETURN OLD;
END
$$;

DO $$
DECLARE
    t text;
BEGIN
    -- the syncable tables (the spec's list; open stock-takes too, so a device can scan into one)
    FOREACH t IN ARRAY ARRAY['organisation', 'branch', 'location', 'organisation_sector', 'asset_category', 'field_definition',
                             'category_field', 'asset', 'media', 'movement', 'movement_item', 'stocktake',
                             'asset_code_setting', 'code_pattern', 'evidence_rule']
    LOOP
        -- the volatile defaults number the rows already there (the table is rewritten once)
        EXECUTE format('ALTER TABLE %I ADD COLUMN change_seq bigint NOT NULL DEFAULT nextval(''sync_change_seq'')', t);
        EXECUTE format('ALTER TABLE %I ADD COLUMN change_txid bigint NOT NULL DEFAULT txid_current()', t);
        EXECUTE format('CREATE TRIGGER sync_mark_change BEFORE INSERT OR UPDATE ON %I FOR EACH ROW EXECUTE FUNCTION sync_mark_change()', t);
        IF t = 'organisation' THEN
            EXECUTE 'CREATE INDEX ix_organisation_sync_feed ON organisation (id, change_txid, change_seq)';
        ELSE
            EXECUTE format('CREATE INDEX %I ON %I (organisation_id, change_txid, change_seq)', 'ix_' || t || '_sync_feed', t);
            EXECUTE format('CREATE TRIGGER sync_mark_delete AFTER DELETE ON %I FOR EACH ROW EXECUTE FUNCTION sync_mark_delete(%L)', t, t);
        END IF;
    END LOOP;
END
$$;

-- the asset's version after each event: an offline edit can tell which fields changed on the server since it read
ALTER TABLE asset_event ADD COLUMN asset_version bigint;

-- a phone or tablet of one member
CREATE TABLE device (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    membership_id   uuid NOT NULL,
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 80),
    platform        text NOT NULL CHECK (platform IN ('ANDROID', 'IOS')),
    app_version     text NOT NULL CHECK (length(app_version) BETWEEN 1 AND 40),
    last_sync_at    timestamptz,
    -- the last cursor handed out by /sync/changes
    last_cursor     text,
    -- the branches and sectors the device was last synced for: a change sends deletes (lost) or a full resync (gained)
    synced_scope    jsonb,
    revoked_at      timestamptz,
    revoked_by      text,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_device_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_device_membership FOREIGN KEY (organisation_id, membership_id) REFERENCES membership (organisation_id, id)
);
CREATE INDEX ix_device_membership ON device (organisation_id, membership_id);

-- asset-code numbers reserved from a counter (Phase 2 code_counter) for codes made offline
CREATE TABLE device_code_block (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    device_id       uuid NOT NULL,
    scope_key       text NOT NULL,
    counter_name    text NOT NULL,
    -- the rendered pattern, so the device makes the same codes: prefix + number (padded to width) + suffix
    prefix          text NOT NULL,
    suffix          text NOT NULL,
    width           integer NOT NULL CHECK (width BETWEEN 1 AND 12),
    range_from      bigint NOT NULL CHECK (range_from > 0),
    range_to        bigint NOT NULL,
    -- the highest number used so far (range_from - 1: none)
    used_up_to      bigint NOT NULL,
    expires_at      timestamptz NOT NULL,
    returned_at     timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_device_code_block_range CHECK (range_to >= range_from AND used_up_to BETWEEN range_from - 1 AND range_to),
    CONSTRAINT fk_device_code_block_device FOREIGN KEY (organisation_id, device_id) REFERENCES device (organisation_id, id)
);
CREATE INDEX ix_device_code_block_device ON device_code_block (device_id) WHERE returned_at IS NULL;

-- what the device holds: deletes go only to devices that had the row, so nothing out of reach is ever named
CREATE TABLE device_sync_item (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    device_id       uuid NOT NULL,
    entity          text NOT NULL,
    entity_id       uuid NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_device_sync_item UNIQUE (device_id, entity, entity_id),
    CONSTRAINT fk_device_sync_item_device FOREIGN KEY (organisation_id, device_id) REFERENCES device (organisation_id, id)
);

-- every pushed action, by its idempotency key: a push sent twice applies nothing twice
CREATE TABLE sync_action (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    device_id       uuid NOT NULL,
    membership_id   uuid NOT NULL,
    idempotency_key text NOT NULL CHECK (length(idempotency_key) BETWEEN 8 AND 128),
    action_type     text NOT NULL,
    entity_id       uuid,
    occurred_at     timestamptz,
    result          text NOT NULL CHECK (result IN ('APPLIED', 'CONFLICT', 'REJECTED')),
    error_code      text,
    message         text,
    new_version     bigint,
    -- a rejected action kept for review (a typed code already in use): what the device sent
    held            boolean NOT NULL DEFAULT false,
    payload         jsonb,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_sync_action_key UNIQUE (device_id, idempotency_key),
    CONSTRAINT fk_sync_action_device FOREIGN KEY (organisation_id, device_id) REFERENCES device (organisation_id, id)
);
CREATE INDEX ix_sync_action_held ON sync_action (organisation_id, created_at) WHERE held;

-- an offline edit of a field that also changed on the server: the server value stays until someone decides
CREATE TABLE sync_conflict (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    device_id       uuid NOT NULL,
    membership_id   uuid NOT NULL,
    field           text NOT NULL,
    server_value    jsonb,
    device_value    jsonb,
    base_version    bigint NOT NULL,
    status          text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'KEPT_SERVER', 'KEPT_DEVICE', 'MERGED')),
    resolved_value  jsonb,
    resolved_by     text,
    resolved_at     timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_sync_conflict_resolved CHECK ((status = 'OPEN') = (resolved_at IS NULL)),
    CONSTRAINT fk_sync_conflict_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_sync_conflict_device FOREIGN KEY (organisation_id, device_id) REFERENCES device (organisation_id, id)
);
CREATE INDEX ix_sync_conflict_open ON sync_conflict (organisation_id, status, created_at);
CREATE INDEX ix_sync_conflict_asset ON sync_conflict (asset_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['sync_tombstone', 'device', 'device_code_block', 'device_sync_item', 'sync_action', 'sync_conflict']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- see and revoke every member's devices (a member always manages their own)
INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'DEVICE_MANAGE', 'See and revoke the devices of every member');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES ('OWNER', 'DEVICE_MANAGE'), ('ADMIN', 'DEVICE_MANAGE')) AS r (role_code, permission_code);
