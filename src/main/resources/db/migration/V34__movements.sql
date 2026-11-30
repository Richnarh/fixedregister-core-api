-- Phase 3: movements and third parties.
--
-- A movement takes assets away from their usual place and, except for a disposal, brings them somewhere: to
-- another location of the branch (WITHIN_BRANCH), to another branch (BRANCH_TO_BRANCH), to a third party and back
-- (THIRD_PARTY), or out of the organisation for disposal (DISPOSAL). Movements to another organisation on the
-- platform come in Phase 4. It is numbered per organisation and year (MV-2026-00042).
--
-- movement_item is one asset of a movement. It is held (the movement holds the asset) from the request until the
-- asset is received, and while a shortage is unresolved. The partial unique index lets an asset be in
-- one movement at a time, so it is never in two places at once.
--
-- movement_step is the movement's timeline (who, when, where), append-only like the asset ledger.
-- third_party is the organisation's register of repairers, customers, contractors, lessors and so on.
-- movement_route_setting holds the expected days in transit: the organisation's default (no branches) or one
-- route's (from and to branch).

CREATE TABLE third_party (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 200),
    type            text NOT NULL CHECK (type IN ('VENDOR_REPAIRER', 'CUSTOMER', 'CONTRACTOR', 'LESSOR',
                                                  'GOVERNMENT_AGENCY', 'INDIVIDUAL')),
    contact_person  text CHECK (contact_person IS NULL OR length(contact_person) <= 200),
    phone           text CHECK (phone IS NULL OR length(phone) <= 40),
    email           text CHECK (email IS NULL OR length(email) <= 254),
    digital_address text CHECK (digital_address IS NULL OR length(digital_address) <= 40),
    notes           text CHECK (notes IS NULL OR length(notes) <= 2000),
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_third_party_org_id UNIQUE (organisation_id, id)
);
CREATE UNIQUE INDEX uq_third_party_name ON third_party (organisation_id, lower(btrim(name))) WHERE deleted_at IS NULL;

CREATE TABLE movement_route_setting (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- both NULL: the organisation's default; both set: one route (from = to for moves within that branch)
    from_branch_id  uuid,
    to_branch_id    uuid,
    expected_days   integer NOT NULL CHECK (expected_days BETWEEN 1 AND 365),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_route_both_or_none CHECK ((from_branch_id IS NULL) = (to_branch_id IS NULL)),
    CONSTRAINT fk_route_from FOREIGN KEY (organisation_id, from_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_route_to FOREIGN KEY (organisation_id, to_branch_id) REFERENCES branch (organisation_id, id)
);
CREATE UNIQUE INDEX uq_route_setting ON movement_route_setting
    (organisation_id, COALESCE(from_branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
     COALESCE(to_branch_id, '00000000-0000-0000-0000-000000000000'::uuid));

CREATE TABLE movement (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    number                     text NOT NULL CHECK (number ~ '^MV-[0-9]{4}-[0-9]{5,}$'),
    type                       text NOT NULL CHECK (type IN ('WITHIN_BRANCH', 'BRANCH_TO_BRANCH', 'THIRD_PARTY', 'DISPOSAL')),
    status                     text NOT NULL CHECK (status IN ('REQUESTED', 'APPROVED', 'IN_TRANSIT', 'WITH_THIRD_PARTY',
                                                               'RECEIVED', 'COMPLETED', 'CANCELLED')),
    from_branch_id             uuid NOT NULL,
    to_branch_id               uuid,
    to_location_id             uuid,
    third_party_id             uuid,
    purpose                    text CHECK (purpose IS NULL OR purpose IN ('REPAIR', 'HIRE', 'LOAN', 'CALIBRATION',
                                                                          'CONTRACT_WORK', 'SALE', 'SCRAP', 'OTHER')),
    reference                  text CHECK (reference IS NULL OR length(reference) <= 100),
    notes                      text CHECK (notes IS NULL OR length(notes) <= 2000),
    -- arrival for a move, return for a third party; set on request or from the route's days at dispatch
    expected_on                date,
    agreed_charges             numeric(14, 2) CHECK (agreed_charges IS NULL OR agreed_charges >= 0),
    currency                   text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    carrier                    text CHECK (carrier IS NULL OR length(carrier) <= 200),
    vehicle_registration       text CHECK (vehicle_registration IS NULL OR length(vehicle_registration) <= 40),
    waybill_number             text CHECK (waybill_number IS NULL OR length(waybill_number) <= 100),
    -- the acquisition cost of its assets when requested, for totals and approval thresholds
    total_value                numeric(16, 2) NOT NULL DEFAULT 0 CHECK (total_value >= 0),
    requested_by_membership_id uuid,
    requested_at               timestamptz NOT NULL DEFAULT now(),
    approved_at                timestamptz,
    dispatched_at              timestamptz,
    received_at                timestamptz,
    completed_at               timestamptz,
    cancelled_at               timestamptz,
    cancel_reason              text CHECK (cancel_reason IS NULL OR length(cancel_reason) <= 500),
    recalled_at                timestamptz,
    -- the last overdue alert sent, so each overdue movement is announced once per expected date
    overdue_alerted_on         date,
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_movement_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_movement_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_movement_from FOREIGN KEY (organisation_id, from_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_movement_to FOREIGN KEY (organisation_id, to_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_movement_to_location FOREIGN KEY (organisation_id, to_branch_id, to_location_id)
        REFERENCES location (organisation_id, branch_id, id),
    CONSTRAINT fk_movement_third_party FOREIGN KEY (organisation_id, third_party_id)
        REFERENCES third_party (organisation_id, id),
    CONSTRAINT fk_movement_requester FOREIGN KEY (organisation_id, requested_by_membership_id)
        REFERENCES membership (organisation_id, id),
    -- what each type goes to
    CONSTRAINT ck_movement_route CHECK (
        (type = 'WITHIN_BRANCH' AND to_branch_id = from_branch_id AND to_location_id IS NOT NULL AND third_party_id IS NULL)
        OR (type = 'BRANCH_TO_BRANCH' AND to_branch_id IS NOT NULL AND to_branch_id <> from_branch_id AND third_party_id IS NULL)
        OR (type = 'THIRD_PARTY' AND to_branch_id IS NULL AND to_location_id IS NULL AND third_party_id IS NOT NULL)
        OR (type = 'DISPOSAL' AND to_branch_id IS NULL AND to_location_id IS NULL)),
    -- statuses each type can reach
    CONSTRAINT ck_movement_status CHECK (
        (status <> 'WITH_THIRD_PARTY' OR type = 'THIRD_PARTY')
        AND (status <> 'IN_TRANSIT' OR type <> 'THIRD_PARTY')
        AND (status <> 'RECEIVED' OR type <> 'DISPOSAL'))
);
CREATE INDEX ix_movement_from ON movement (organisation_id, from_branch_id);
CREATE INDEX ix_movement_to ON movement (organisation_id, to_branch_id) WHERE to_branch_id IS NOT NULL;
CREATE INDEX ix_movement_open ON movement (organisation_id, status) WHERE status NOT IN ('COMPLETED', 'CANCELLED');
CREATE INDEX ix_movement_third_party ON movement (organisation_id, third_party_id) WHERE third_party_id IS NOT NULL;

CREATE TABLE movement_item (
    id                    uuid PRIMARY KEY,
    organisation_id       uuid NOT NULL REFERENCES organisation (id),
    movement_id           uuid NOT NULL,
    asset_id              uuid NOT NULL,
    status                text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'DISPATCHED', 'RECEIVED', 'SHORT')),
    -- held by the movement (see above); kept by the service, checked by the index below
    held                  boolean NOT NULL DEFAULT true,
    -- where the asset was and what it was, to put it back on a return or a cancelled dispatch
    from_location_id      uuid,
    prior_status          text NOT NULL,
    -- its value when requested
    value                 numeric(14, 2),
    condition_at_dispatch text CHECK (condition_at_dispatch IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    condition_at_receipt  text CHECK (condition_at_receipt IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    dispatched_at         timestamptz,
    received_at           timestamptz,
    -- a difference found on receipt: SHORT (not arrived) or DAMAGED (arrived damaged), until resolved
    difference            text CHECK (difference IN ('SHORT', 'DAMAGED')),
    difference_note       text CHECK (difference_note IS NULL OR length(difference_note) <= 1000),
    reported_at           timestamptz,
    resolution            text CHECK (resolution IN ('FOUND', 'REPAIRED', 'CLAIMED', 'WRITTEN_OFF')),
    resolution_note       text CHECK (resolution_note IS NULL OR length(resolution_note) <= 1000),
    resolved_at           timestamptz,
    resolved_by           text,
    version               bigint NOT NULL DEFAULT 0,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            text,
    updated_at            timestamptz,
    updated_by            text,
    deleted_at            timestamptz,
    CONSTRAINT uq_movement_item_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_movement_item_asset UNIQUE (movement_id, asset_id),
    CONSTRAINT fk_movement_item_movement FOREIGN KEY (organisation_id, movement_id) REFERENCES movement (organisation_id, id),
    CONSTRAINT fk_movement_item_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT ck_movement_item_difference CHECK (
        (difference IS NULL AND resolution IS NULL)
        OR (difference = 'SHORT' AND status = 'SHORT')
        OR (difference = 'DAMAGED' AND status = 'RECEIVED')),
    CONSTRAINT ck_movement_item_resolution CHECK (
        resolution IS NULL OR resolution IN ('FOUND', 'CLAIMED', 'WRITTEN_OFF') AND difference = 'SHORT'
        OR resolution IN ('REPAIRED', 'CLAIMED', 'WRITTEN_OFF') AND difference = 'DAMAGED')
);
-- an asset is in at most one open movement
CREATE UNIQUE INDEX uq_movement_item_open_asset ON movement_item (organisation_id, asset_id) WHERE held;
CREATE INDEX ix_movement_item_movement ON movement_item (organisation_id, movement_id);
CREATE INDEX ix_movement_item_exception ON movement_item (organisation_id) WHERE difference IS NOT NULL AND resolution IS NULL;

CREATE TABLE movement_step (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    movement_id     uuid NOT NULL,
    step            text NOT NULL CHECK (step ~ '^[A-Z_]{3,40}$'),
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    actor_email     text,
    -- where it was done, when sent from a phone
    latitude        double precision CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    longitude       double precision CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    data            jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(data) = 'object'),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_movement_step_movement FOREIGN KEY (organisation_id, movement_id) REFERENCES movement (organisation_id, id),
    CONSTRAINT ck_movement_step_place CHECK ((latitude IS NULL) = (longitude IS NULL))
);
CREATE INDEX ix_movement_step_movement ON movement_step (organisation_id, movement_id, occurred_at);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['third_party', 'movement_route_setting', 'movement', 'movement_item', 'movement_step']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- the timeline is append-only for the app
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON movement_step FROM asset_app;
    END IF;
END
$$;

-- Files on a movement: the waybill, photos at dispatch and receipt, the signed hand-over, the third party's receipt.
ALTER TABLE media DROP CONSTRAINT media_target_type_check;
ALTER TABLE media ADD CONSTRAINT media_target_type_check CHECK (target_type IN ('asset', 'asset_event', 'movement'));

-- The overdue alert job runs with no signed-in person, and row-level security hides every organisation's rows from
-- it. This function, owned by the migration role, tells it only which organisations have a movement to announce
-- (overdue today and not yet announced for its expected date); the job then binds each organisation and reads its
-- movements under row-level security like any request. It returns ids and nothing else. Row-level security is
-- forced on the owner too, so the owner (the role running this migration, never the app) gets a read-only policy
-- of its own on movement; asset_app can only call the function.
DO $$
BEGIN
    -- only where the app has a role of its own: when the app connects as the migration role (one-role local setups)
    -- the policy would let it read every organisation's movements, so it is left out and the job finds nothing there
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY overdue_scan ON movement FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;
CREATE FUNCTION movement_orgs_with_overdue(today date) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM movement
WHERE status IN ('IN_TRANSIT', 'WITH_THIRD_PARTY') AND deleted_at IS NULL
  AND expected_on < today AND (overdue_alerted_on IS NULL OR overdue_alerted_on < expected_on)
$$;
REVOKE ALL ON FUNCTION movement_orgs_with_overdue(date) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION movement_orgs_with_overdue(date) TO asset_app;
    END IF;
END
$$;
