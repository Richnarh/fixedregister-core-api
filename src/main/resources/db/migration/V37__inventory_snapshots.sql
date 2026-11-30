-- Phase 3: month-end inventory snapshots.
--
-- Shortly after each month ends the organisation's inventory (every asset not disposed of: where it is, who holds
-- it, its status, condition, sector, category and cost) is stored as it is. "As at" inventory is rebuilt from the
-- asset ledger; the stored snapshot is the independent record it must match (GET /inventory/snapshots/{period}/check).
-- inventory_snapshot_run is one snapshot (organisation, month-end date, when it was taken); inventory_snapshot its rows.

CREATE TABLE inventory_snapshot_run (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- the month's last day
    period          date NOT NULL CHECK (period = (date_trunc('month', period) + interval '1 month - 1 day')::date),
    taken_at        timestamptz NOT NULL,
    assets          integer NOT NULL CHECK (assets >= 0),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_inventory_snapshot_run_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_inventory_snapshot_run_period UNIQUE (organisation_id, period)
);

CREATE TABLE inventory_snapshot (
    id                      uuid PRIMARY KEY,
    organisation_id         uuid NOT NULL REFERENCES organisation (id),
    run_id                  uuid NOT NULL,
    asset_id                uuid NOT NULL,
    branch_id               uuid NOT NULL,
    location_id             uuid,
    custodian_membership_id uuid,
    status                  text NOT NULL,
    current_condition       text,
    sector_code             text NOT NULL,
    category_id             uuid NOT NULL,
    cost                    numeric(14, 2),
    currency                text,
    version                 bigint NOT NULL DEFAULT 0,
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              text,
    updated_at              timestamptz,
    updated_by              text,
    deleted_at              timestamptz,
    CONSTRAINT uq_inventory_snapshot_asset UNIQUE (run_id, asset_id),
    CONSTRAINT fk_inventory_snapshot_run FOREIGN KEY (organisation_id, run_id) REFERENCES inventory_snapshot_run (organisation_id, id),
    CONSTRAINT fk_inventory_snapshot_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_inventory_snapshot_run ON inventory_snapshot (organisation_id, run_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['inventory_snapshot_run', 'inventory_snapshot']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- a snapshot is a record: the app writes it once and never changes it
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON inventory_snapshot, inventory_snapshot_run FROM asset_app;
    END IF;
END
$$;

-- The snapshot job runs with no signed-in person, like the overdue alerts (V34): this function, owned by the migration
-- role, tells it which active organisations (existing before the month ended) have no snapshot of the month yet. It
-- returns ids and nothing else; the job then takes each one with that organisation bound, under row-level security.
-- Row-level security is forced on the owner too, so the owner gets read-only policies of its own on the two tables it
-- reads, only where the app has a role of its own (as in V34).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY snapshot_scan ON organisation FOR SELECT TO %I USING (true)', current_user);
        EXECUTE format('CREATE POLICY snapshot_scan ON inventory_snapshot_run FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;
CREATE FUNCTION inventory_orgs_due(month_end date) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT o.id FROM organisation o
WHERE o.status = 'ACTIVE' AND o.deleted_at IS NULL AND o.created_at < month_end + 1
  AND NOT EXISTS (SELECT 1 FROM inventory_snapshot_run r WHERE r.organisation_id = o.id AND r.period = month_end)
$$;
REVOKE ALL ON FUNCTION inventory_orgs_due(date) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION inventory_orgs_due(date) TO asset_app;
    END IF;
END
$$;
