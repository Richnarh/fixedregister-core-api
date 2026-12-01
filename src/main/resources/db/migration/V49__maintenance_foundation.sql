-- Phase 6 foundation: maintenance and work orders. Every table is a tenant table (organisation_id, the base columns,
-- the standard policy). Plans, meter readings, work orders and downtime are the core; fault requests and the public
-- QR token, stores, parts, stock and service contracts are built on the same tables by the rest of the phase.

-- ---- settings: one row per organisation (defaults when there is none)
CREATE TABLE maintenance_settings (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    -- {"CRITICAL": {"responseHours": 2, "completionHours": 24}, ...}
    priority_targets       jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(priority_targets) = 'object'),
    -- an actual cost above the approved amount by more than this % goes back through approval
    extra_cost_tolerance   numeric(5, 2) NOT NULL DEFAULT 20 CHECK (extra_cost_tolerance BETWEEN 0 AND 1000),
    -- maintenance cost over 12 months above this % of book (or replacement) value flags the asset
    repair_replace_percent numeric(5, 2) NOT NULL DEFAULT 50 CHECK (repair_replace_percent BETWEEN 1 AND 1000),
    public_faults          boolean NOT NULL DEFAULT false,
    default_lead_days      integer NOT NULL DEFAULT 7 CHECK (default_lead_days BETWEEN 0 AND 365),
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT uq_maintenance_settings_org UNIQUE (organisation_id)
);

-- ---- preventive plans
CREATE TABLE maintenance_plan (
    id                             uuid PRIMARY KEY,
    organisation_id                uuid NOT NULL REFERENCES organisation (id),
    name                           text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    plan_type                      text NOT NULL DEFAULT 'PREVENTIVE' CHECK (plan_type IN ('PREVENTIVE', 'INSPECTION', 'CALIBRATION')),
    sector_code                    text NOT NULL,
    -- one asset, or every asset of a category (and those below it) in the branch and those below it
    asset_id                       uuid,
    category_id                    uuid,
    branch_id                      uuid NOT NULL,
    calendar_interval              integer CHECK (calendar_interval BETWEEN 1 AND 1000),
    calendar_unit                  text CHECK (calendar_unit IN ('DAY', 'WEEK', 'MONTH', 'YEAR')),
    meter_field_key                text CHECK (meter_field_key IS NULL OR meter_field_key ~ '^[a-z][a-z0-9_]{1,39}$'),
    meter_interval                 numeric(14, 2) CHECK (meter_interval > 0),
    rule                           text NOT NULL DEFAULT 'FIRST' CHECK (rule IN ('FIRST', 'CALENDAR', 'METER')),
    basis                          text NOT NULL DEFAULT 'FLOATING' CHECK (basis IN ('FIXED', 'FLOATING')),
    -- the first due date of a fixed schedule (later ones keep its rhythm); a floating one counts from the last service
    anchor_date                    date,
    lead_days                      integer NOT NULL DEFAULT 7 CHECK (lead_days BETWEEN 0 AND 365),
    lead_meter                     numeric(14, 2) NOT NULL DEFAULT 0 CHECK (lead_meter >= 0),
    priority                       text NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    default_assignee_membership_id uuid,
    default_vendor_id              uuid,
    -- parts expected for each service: [{"partId": ..., "quantity": ...}]
    expected_parts                 jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(expected_parts) = 'array'),
    -- dates no work is created for: [{"from": "2026-06-01", "to": "2026-06-30"}] (MM-DD for every year: "06-01")
    blackout                       jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(blackout) = 'array'),
    description                    text CHECK (description IS NULL OR length(description) <= 2000),
    active                         boolean NOT NULL DEFAULT true,
    version                        bigint NOT NULL DEFAULT 0,
    created_at                     timestamptz NOT NULL DEFAULT now(),
    created_by                     text,
    updated_at                     timestamptz,
    updated_by                     text,
    deleted_at                     timestamptz,
    CONSTRAINT uq_maintenance_plan_org_id UNIQUE (organisation_id, id),
    CONSTRAINT ck_maintenance_plan_target CHECK ((asset_id IS NULL) <> (category_id IS NULL)),
    CONSTRAINT ck_maintenance_plan_calendar CHECK ((calendar_interval IS NULL) = (calendar_unit IS NULL)),
    CONSTRAINT ck_maintenance_plan_meter CHECK ((meter_field_key IS NULL) = (meter_interval IS NULL)),
    CONSTRAINT ck_maintenance_plan_rule CHECK (
        (rule = 'CALENDAR' AND calendar_interval IS NOT NULL)
        OR (rule = 'METER' AND meter_interval IS NOT NULL)
        OR (rule = 'FIRST' AND (calendar_interval IS NOT NULL OR meter_interval IS NOT NULL))),
    CONSTRAINT fk_maintenance_plan_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_maintenance_plan_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id),
    CONSTRAINT fk_maintenance_plan_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id)
);
CREATE INDEX ix_maintenance_plan_asset ON maintenance_plan (organisation_id, asset_id) WHERE asset_id IS NOT NULL;
CREATE INDEX ix_maintenance_plan_category ON maintenance_plan (organisation_id, category_id) WHERE category_id IS NOT NULL;

CREATE TABLE maintenance_plan_task (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    plan_id                uuid NOT NULL,
    seq                    integer NOT NULL CHECK (seq >= 1),
    text                   text NOT NULL CHECK (length(btrim(text)) BETWEEN 1 AND 300),
    kind                   text NOT NULL DEFAULT 'CHECK' CHECK (kind IN ('CHECK', 'VALUE')),
    unit                   text CHECK (unit IS NULL OR length(unit) <= 20),
    fail_raises_corrective boolean NOT NULL DEFAULT false,
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT fk_maintenance_plan_task_plan FOREIGN KEY (organisation_id, plan_id) REFERENCES maintenance_plan (organisation_id, id)
);
CREATE INDEX ix_maintenance_plan_task_plan ON maintenance_plan_task (organisation_id, plan_id, seq);

-- where each asset of a plan stands: its last service and its next due point
CREATE TABLE plan_asset_state (
    id                 uuid PRIMARY KEY,
    organisation_id    uuid NOT NULL REFERENCES organisation (id),
    plan_id            uuid NOT NULL,
    asset_id           uuid NOT NULL,
    last_done_at       date,
    last_done_meter    numeric(14, 2),
    next_due_date      date,
    next_due_meter     numeric(14, 2),
    projected_due_date date,
    version            bigint NOT NULL DEFAULT 0,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         text,
    updated_at         timestamptz,
    updated_by         text,
    deleted_at         timestamptz,
    CONSTRAINT uq_plan_asset_state UNIQUE (organisation_id, plan_id, asset_id),
    CONSTRAINT fk_plan_asset_state_plan FOREIGN KEY (organisation_id, plan_id) REFERENCES maintenance_plan (organisation_id, id),
    CONSTRAINT fk_plan_asset_state_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);

-- ---- meters: km, engine hours, cycles (a number field of the category)
CREATE TABLE meter_reading (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    asset_id                 uuid NOT NULL,
    field_key                text NOT NULL CHECK (field_key ~ '^[a-z][a-z0-9_]{1,39}$'),
    value                    numeric(14, 2) NOT NULL CHECK (value >= 0),
    read_at                  timestamptz NOT NULL,
    source                   text NOT NULL DEFAULT 'WEB' CHECK (source IN ('WEB', 'MOBILE', 'API', 'TRACKER')),
    entered_by_membership_id uuid,
    -- a reading below the one before is allowed only as a reset (a new meter), with the reason
    is_reset                 boolean NOT NULL DEFAULT false,
    reset_reason             text CHECK (reset_reason IS NULL OR length(reset_reason) <= 500),
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT ck_meter_reading_reset CHECK (NOT is_reset OR reset_reason IS NOT NULL),
    CONSTRAINT fk_meter_reading_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_meter_reading_asset ON meter_reading (organisation_id, asset_id, field_key, read_at DESC);

-- ---- faults
CREATE TABLE fault_request (
    id                        uuid PRIMARY KEY,
    organisation_id           uuid NOT NULL REFERENCES organisation (id),
    reference                 text NOT NULL,
    asset_id                  uuid NOT NULL,
    branch_id                 uuid NOT NULL,
    channel                   text NOT NULL CHECK (channel IN ('APP', 'PUBLIC_QR')),
    description               text NOT NULL CHECK (length(btrim(description)) BETWEEN 1 AND 2000),
    usable                    boolean NOT NULL,
    priority                  text CHECK (priority IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    reporter_name             text CHECK (reporter_name IS NULL OR length(reporter_name) <= 120),
    reporter_phone            text CHECK (reporter_phone IS NULL OR length(reporter_phone) <= 30),
    reported_by_membership_id uuid,
    status                    text NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW', 'CONVERTED', 'MERGED', 'DISMISSED')),
    work_order_id             uuid,
    dismiss_reason            text CHECK (dismiss_reason IS NULL OR length(dismiss_reason) <= 1000),
    ip_hash                   text,
    version                   bigint NOT NULL DEFAULT 0,
    created_at                timestamptz NOT NULL DEFAULT now(),
    created_by                text,
    updated_at                timestamptz,
    updated_by                text,
    deleted_at                timestamptz,
    CONSTRAINT uq_fault_request_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_fault_request_reference UNIQUE (organisation_id, reference),
    CONSTRAINT fk_fault_request_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_fault_request_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id)
);
CREATE INDEX ix_fault_request_inbox ON fault_request (organisation_id, status, created_at DESC);
CREATE INDEX ix_fault_request_asset ON fault_request (organisation_id, asset_id, created_at);

-- the QR fault link: one per asset (the raw token is shown once; only its hash is stored)
CREATE TABLE asset_public_token (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    token_hash      text NOT NULL UNIQUE,
    active          boolean NOT NULL DEFAULT true,
    revoked_at      timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_asset_public_token_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE UNIQUE INDEX uq_asset_public_token_active ON asset_public_token (organisation_id, asset_id) WHERE active AND deleted_at IS NULL;

-- ---- vendors' service contracts (the vendor is a Phase 3 third party)
CREATE TABLE service_contract (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    vendor_id       uuid NOT NULL,
    number          text NOT NULL CHECK (length(btrim(number)) BETWEEN 1 AND 60),
    -- {"assetIds": [...], "categoryIds": [...], "branchIds": [...]}
    scope           jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(scope) = 'object'),
    start_date      date NOT NULL,
    end_date        date NOT NULL,
    value           numeric(14, 2) CHECK (value >= 0),
    currency        text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    payment_terms   text CHECK (payment_terms IS NULL OR length(payment_terms) <= 500),
    visits_per_year integer CHECK (visits_per_year BETWEEN 0 AND 365),
    -- {"CRITICAL": {"responseHours": 4, "completionHours": 48}, ...}
    targets         jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(targets) = 'object'),
    parts_included  boolean NOT NULL DEFAULT false,
    notes           text CHECK (notes IS NULL OR length(notes) <= 2000),
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_service_contract_org_id UNIQUE (organisation_id, id),
    CONSTRAINT ck_service_contract_dates CHECK (end_date >= start_date),
    CONSTRAINT fk_service_contract_vendor FOREIGN KEY (organisation_id, vendor_id) REFERENCES third_party (organisation_id, id)
);
CREATE INDEX ix_service_contract_vendor ON service_contract (organisation_id, vendor_id);

-- ---- work orders
CREATE TABLE work_order (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    number                     text NOT NULL,
    type                       text NOT NULL CHECK (type IN ('PREVENTIVE', 'CORRECTIVE', 'INSPECTION', 'CALIBRATION', 'EMERGENCY')),
    priority                   text NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    status                     text NOT NULL DEFAULT 'OPEN'
                                   CHECK (status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED',
                                                     'CLOSED', 'CANCELLED', 'REJECTED')),
    asset_id                   uuid NOT NULL,
    branch_id                  uuid NOT NULL,
    sector_code                text NOT NULL,
    plan_id                    uuid,
    fault_request_id           uuid,
    title                      text NOT NULL CHECK (length(btrim(title)) BETWEEN 1 AND 200),
    description                text CHECK (description IS NULL OR length(description) <= 4000),
    -- taken out of service: the asset is UNDER_REPAIR and downtime runs
    out_of_service             boolean NOT NULL DEFAULT false,
    prior_status               text,
    assignee_membership_id     uuid,
    vendor_id                  uuid,
    contract_id                uuid,
    offsite                    boolean NOT NULL DEFAULT false,
    movement_id                uuid,
    estimated_cost             numeric(14, 2) CHECK (estimated_cost >= 0),
    approved_amount            numeric(14, 2) CHECK (approved_amount >= 0),
    currency                   text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    -- a preventive work order: the due point that created it
    due_date                   date,
    due_meter                  numeric(14, 2),
    assigned_at                timestamptz,
    response_due_at            timestamptz,
    completion_due_at          timestamptz,
    started_at                 timestamptz,
    completed_at               timestamptz,
    closed_at                  timestamptz,
    condition_after            text CHECK (condition_after IN ('NEW', 'GOOD', 'FAIR', 'POOR', 'BROKEN')),
    beyond_repair              boolean NOT NULL DEFAULT false,
    is_improvement             boolean NOT NULL DEFAULT false,
    meter_at_completion        numeric(14, 2),
    completion_note            text CHECK (completion_note IS NULL OR length(completion_note) <= 4000),
    sla_response_met           boolean,
    sla_resolution_met         boolean,
    hold_reason                text CHECK (hold_reason IS NULL OR length(hold_reason) <= 1000),
    cancel_reason              text CHECK (cancel_reason IS NULL OR length(cancel_reason) <= 1000),
    created_by_membership_id   uuid,
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_work_order_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_work_order_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_work_order_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_work_order_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_work_order_plan FOREIGN KEY (organisation_id, plan_id) REFERENCES maintenance_plan (organisation_id, id),
    CONSTRAINT fk_work_order_fault FOREIGN KEY (organisation_id, fault_request_id) REFERENCES fault_request (organisation_id, id),
    CONSTRAINT fk_work_order_vendor FOREIGN KEY (organisation_id, vendor_id) REFERENCES third_party (organisation_id, id),
    CONSTRAINT fk_work_order_contract FOREIGN KEY (organisation_id, contract_id) REFERENCES service_contract (organisation_id, id),
    CONSTRAINT fk_work_order_assignee FOREIGN KEY (organisation_id, assignee_membership_id) REFERENCES membership (organisation_id, id)
);
-- a plan never has two open work orders for one asset, even when the nightly run and a new reading meet
CREATE UNIQUE INDEX uq_work_order_plan_open ON work_order (organisation_id, plan_id, asset_id)
    WHERE plan_id IS NOT NULL AND deleted_at IS NULL
      AND status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD');
CREATE INDEX ix_work_order_list ON work_order (organisation_id, status, created_at DESC);
CREATE INDEX ix_work_order_asset ON work_order (organisation_id, asset_id, created_at);
CREATE INDEX ix_work_order_assignee ON work_order (organisation_id, assignee_membership_id) WHERE assignee_membership_id IS NOT NULL;
ALTER TABLE fault_request ADD CONSTRAINT fk_fault_request_work_order
    FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id);

CREATE TABLE work_order_task (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    work_order_id          uuid NOT NULL,
    seq                    integer NOT NULL CHECK (seq >= 1),
    text                   text NOT NULL CHECK (length(btrim(text)) BETWEEN 1 AND 300),
    kind                   text NOT NULL DEFAULT 'CHECK' CHECK (kind IN ('CHECK', 'VALUE')),
    unit                   text CHECK (unit IS NULL OR length(unit) <= 20),
    fail_raises_corrective boolean NOT NULL DEFAULT false,
    result                 text CHECK (result IN ('PASS', 'FAIL', 'NA')),
    value                  numeric(14, 3),
    note                   text CHECK (note IS NULL OR length(note) <= 1000),
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT fk_work_order_task_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id)
);
CREATE INDEX ix_work_order_task_wo ON work_order_task (organisation_id, work_order_id, seq);

CREATE TABLE work_order_labour (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    work_order_id   uuid NOT NULL,
    membership_id   uuid,
    hours           numeric(8, 2) CHECK (hours >= 0),
    rate            numeric(12, 2) CHECK (rate >= 0),
    amount          numeric(14, 2) NOT NULL CHECK (amount >= 0),
    work_date       date NOT NULL,
    note            text CHECK (note IS NULL OR length(note) <= 500),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_work_order_labour_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id)
);
CREATE INDEX ix_work_order_labour_wo ON work_order_labour (organisation_id, work_order_id);

-- ---- stores and parts
CREATE TABLE store (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    branch_id       uuid NOT NULL,
    location_id     uuid,
    name            text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_store_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_store_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_store_location FOREIGN KEY (organisation_id, location_id) REFERENCES location (organisation_id, id)
);

CREATE TABLE part (
    id                  uuid PRIMARY KEY,
    organisation_id     uuid NOT NULL REFERENCES organisation (id),
    part_number         text NOT NULL CHECK (length(btrim(part_number)) BETWEEN 1 AND 60),
    name                text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 200),
    unit                text NOT NULL DEFAULT 'each' CHECK (length(btrim(unit)) BETWEEN 1 AND 20),
    category            text CHECK (category IS NULL OR length(category) <= 80),
    -- {"categoryIds": [...], "assetIds": [...]}
    compatible          jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(compatible) = 'object'),
    preferred_vendor_id uuid,
    active              boolean NOT NULL DEFAULT true,
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz,
    CONSTRAINT uq_part_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_part_vendor FOREIGN KEY (organisation_id, preferred_vendor_id) REFERENCES third_party (organisation_id, id)
);
CREATE UNIQUE INDEX uq_part_number ON part (organisation_id, lower(part_number)) WHERE deleted_at IS NULL;

-- stock per part and store, changed only with its movement, the row locked (never below zero)
CREATE TABLE part_stock (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    part_id         uuid NOT NULL,
    store_id        uuid NOT NULL,
    quantity        numeric(14, 3) NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    avg_cost        numeric(14, 4) NOT NULL DEFAULT 0 CHECK (avg_cost >= 0),
    min_level       numeric(14, 3) CHECK (min_level >= 0),
    reorder_level   numeric(14, 3) CHECK (reorder_level >= 0),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_part_stock UNIQUE (organisation_id, part_id, store_id),
    CONSTRAINT fk_part_stock_part FOREIGN KEY (organisation_id, part_id) REFERENCES part (organisation_id, id),
    CONSTRAINT fk_part_stock_store FOREIGN KEY (organisation_id, store_id) REFERENCES store (organisation_id, id)
);

CREATE TABLE part_movement (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    part_id              uuid NOT NULL,
    store_id             uuid NOT NULL,
    type                 text NOT NULL CHECK (type IN ('RECEIVE', 'ISSUE', 'RETURN', 'ADJUST', 'TRANSFER_OUT', 'TRANSFER_IN')),
    -- signed: what the store's stock changed by
    quantity             numeric(14, 3) NOT NULL CHECK (quantity <> 0),
    unit_cost            numeric(14, 4) CHECK (unit_cost >= 0),
    work_order_id        uuid,
    -- the other store of a transfer, and the id both halves share
    counterpart_store_id uuid,
    transfer_ref         uuid,
    reference            text CHECK (reference IS NULL OR length(reference) <= 120),
    reason               text CHECK (reason IS NULL OR length(reason) <= 500),
    at                   timestamptz NOT NULL DEFAULT now(),
    by_membership_id     uuid,
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT uq_part_movement_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_part_movement_part FOREIGN KEY (organisation_id, part_id) REFERENCES part (organisation_id, id),
    CONSTRAINT fk_part_movement_store FOREIGN KEY (organisation_id, store_id) REFERENCES store (organisation_id, id),
    CONSTRAINT fk_part_movement_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id)
);
CREATE INDEX ix_part_movement_part ON part_movement (organisation_id, part_id, store_id, at);
CREATE INDEX ix_part_movement_wo ON part_movement (organisation_id, work_order_id) WHERE work_order_id IS NOT NULL;

CREATE TABLE work_order_cost (
    id               uuid PRIMARY KEY,
    organisation_id  uuid NOT NULL REFERENCES organisation (id),
    work_order_id    uuid NOT NULL,
    kind             text NOT NULL CHECK (kind IN ('PARTS', 'VENDOR', 'OTHER')),
    description      text CHECK (description IS NULL OR length(description) <= 300),
    amount           numeric(14, 2) NOT NULL,
    reference        text CHECK (reference IS NULL OR length(reference) <= 120),
    part_movement_id uuid,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT fk_work_order_cost_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id),
    CONSTRAINT fk_work_order_cost_movement FOREIGN KEY (organisation_id, part_movement_id) REFERENCES part_movement (organisation_id, id)
);
CREATE INDEX ix_work_order_cost_wo ON work_order_cost (organisation_id, work_order_id);

-- the work order's timeline (append-only for the app)
CREATE TABLE work_order_step (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    work_order_id   uuid NOT NULL,
    step            text NOT NULL CHECK (step ~ '^[A-Z][A-Z_]{2,39}$'),
    from_status     text,
    to_status       text,
    note            text CHECK (note IS NULL OR length(note) <= 2000),
    data            jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(data) = 'object'),
    actor_membership_id uuid,
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT fk_work_order_step_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id)
);
CREATE INDEX ix_work_order_step_wo ON work_order_step (organisation_id, work_order_id, occurred_at);

-- ---- downtime and operating hours
CREATE TABLE downtime (
    id               uuid PRIMARY KEY,
    organisation_id  uuid NOT NULL REFERENCES organisation (id),
    asset_id         uuid NOT NULL,
    branch_id        uuid NOT NULL,
    work_order_id    uuid,
    fault_request_id uuid,
    cause            text NOT NULL CHECK (cause IN ('BREAKDOWN', 'PREVENTIVE', 'WAITING_PARTS', 'WAITING_VENDOR', 'ACCIDENT', 'POWER', 'OTHER')),
    reason           text CHECK (reason IS NULL OR length(reason) <= 1000),
    started_at       timestamptz NOT NULL,
    ended_at         timestamptz,
    hours            numeric(10, 2) CHECK (hours >= 0),
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT ck_downtime_period CHECK (ended_at IS NULL OR ended_at >= started_at),
    CONSTRAINT fk_downtime_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_downtime_wo FOREIGN KEY (organisation_id, work_order_id) REFERENCES work_order (organisation_id, id),
    CONSTRAINT fk_downtime_fault FOREIGN KEY (organisation_id, fault_request_id) REFERENCES fault_request (organisation_id, id)
);
-- an asset is down at most once at a time
CREATE UNIQUE INDEX uq_downtime_open ON downtime (organisation_id, asset_id) WHERE ended_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_downtime_period ON downtime (organisation_id, started_at);

CREATE TABLE operating_hours (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    category_id     uuid NOT NULL,
    -- {"MON": [["07:00", "18:00"]], ...}; a day left out is closed; {} is 24/7
    weekly_schedule jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(weekly_schedule) = 'object'),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_operating_hours_category UNIQUE (organisation_id, category_id),
    CONSTRAINT fk_operating_hours_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id)
);

-- a member's labour rate (per hour), for labour lines
ALTER TABLE membership ADD COLUMN labour_rate numeric(12, 2) CHECK (labour_rate >= 0);

-- ---- row-level security
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['maintenance_settings', 'maintenance_plan', 'maintenance_plan_task', 'plan_asset_state', 'meter_reading',
                             'fault_request', 'asset_public_token', 'service_contract', 'work_order', 'work_order_task',
                             'work_order_labour', 'store', 'part', 'part_stock', 'part_movement', 'work_order_cost',
                             'work_order_step', 'downtime', 'operating_hours']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    -- the timelines are append-only for the app
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON work_order_step, part_movement FROM asset_app;
    END IF;
END
$$;

-- The nightly scheduler runs with no signed-in person: this function tells it only which organisations have an
-- active plan; it then binds each organisation and works under row-level security (the V34 pattern).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY plan_scan ON maintenance_plan FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;
CREATE FUNCTION maintenance_orgs_with_plans() RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM maintenance_plan WHERE active AND deleted_at IS NULL
$$;
REVOKE ALL ON FUNCTION maintenance_orgs_with_plans() FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION maintenance_orgs_with_plans() TO asset_app;
    END IF;
END
$$;

-- ---- files on work orders, fault requests and contracts
ALTER TABLE media DROP CONSTRAINT media_target_type_check;
ALTER TABLE media ADD CONSTRAINT media_target_type_check
    CHECK (target_type IN ('asset', 'asset_event', 'movement', 'work_order', 'fault_request', 'service_contract'));

-- ---- approvals: work orders above a value go through the Phase 3 levels
ALTER TABLE approval_rule DROP CONSTRAINT approval_rule_subject_type_check;
ALTER TABLE approval_rule ADD CONSTRAINT approval_rule_subject_type_check CHECK (subject_type IN ('MOVEMENT', 'EXIT', 'WORK_ORDER'));
ALTER TABLE approval DROP CONSTRAINT approval_subject_type_check;
ALTER TABLE approval ADD CONSTRAINT approval_subject_type_check CHECK (subject_type IN ('MOVEMENT', 'EXIT', 'WORK_ORDER'));

-- ---- the Technician role and the Phase 6 permissions
INSERT INTO role (id, code, name, is_system) VALUES (gen_random_uuid(), 'TECHNICIAN', 'Technician', true);

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'MAINTENANCE_VIEW', 'View maintenance plans, work orders, faults and downtime'),
    (gen_random_uuid(), 'FAULT_REPORT', 'Report a fault on an asset'),
    (gen_random_uuid(), 'MAINTENANCE_PLAN_MANAGE', 'Create and change maintenance plans'),
    (gen_random_uuid(), 'WORK_ORDER_CREATE', 'Create work orders and triage fault reports'),
    (gen_random_uuid(), 'WORK_ORDER_ASSIGN', 'Assign work orders to staff or vendors'),
    (gen_random_uuid(), 'WORK_ORDER_EXECUTE', 'Start, record and complete work orders'),
    (gen_random_uuid(), 'WORK_ORDER_APPROVE', 'Approve work orders through the approval levels'),
    (gen_random_uuid(), 'WORK_ORDER_CLOSE', 'Close (verify) completed work orders'),
    (gen_random_uuid(), 'PARTS_MANAGE', 'Manage stores, parts and stock'),
    (gen_random_uuid(), 'VENDOR_CONTRACT_MANAGE', 'Manage vendors'' service contracts'),
    (gen_random_uuid(), 'METER_READING_ENTER', 'Enter meter readings'),
    (gen_random_uuid(), 'MAINTENANCE_SETTINGS', 'Set maintenance priorities, tolerances and public fault reporting');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'MAINTENANCE_VIEW'), ('OWNER', 'FAULT_REPORT'), ('OWNER', 'MAINTENANCE_PLAN_MANAGE'), ('OWNER', 'WORK_ORDER_CREATE'),
    ('OWNER', 'WORK_ORDER_ASSIGN'), ('OWNER', 'WORK_ORDER_EXECUTE'), ('OWNER', 'WORK_ORDER_APPROVE'), ('OWNER', 'WORK_ORDER_CLOSE'),
    ('OWNER', 'PARTS_MANAGE'), ('OWNER', 'VENDOR_CONTRACT_MANAGE'), ('OWNER', 'METER_READING_ENTER'), ('OWNER', 'MAINTENANCE_SETTINGS'),
    ('ADMIN', 'MAINTENANCE_VIEW'), ('ADMIN', 'FAULT_REPORT'), ('ADMIN', 'MAINTENANCE_PLAN_MANAGE'), ('ADMIN', 'WORK_ORDER_CREATE'),
    ('ADMIN', 'WORK_ORDER_ASSIGN'), ('ADMIN', 'WORK_ORDER_EXECUTE'), ('ADMIN', 'WORK_ORDER_APPROVE'), ('ADMIN', 'WORK_ORDER_CLOSE'),
    ('ADMIN', 'PARTS_MANAGE'), ('ADMIN', 'VENDOR_CONTRACT_MANAGE'), ('ADMIN', 'METER_READING_ENTER'), ('ADMIN', 'MAINTENANCE_SETTINGS'),
    ('ASSET_MANAGER', 'MAINTENANCE_VIEW'), ('ASSET_MANAGER', 'FAULT_REPORT'), ('ASSET_MANAGER', 'MAINTENANCE_PLAN_MANAGE'),
    ('ASSET_MANAGER', 'WORK_ORDER_CREATE'), ('ASSET_MANAGER', 'WORK_ORDER_ASSIGN'), ('ASSET_MANAGER', 'WORK_ORDER_EXECUTE'),
    ('ASSET_MANAGER', 'WORK_ORDER_CLOSE'), ('ASSET_MANAGER', 'PARTS_MANAGE'), ('ASSET_MANAGER', 'VENDOR_CONTRACT_MANAGE'),
    ('ASSET_MANAGER', 'METER_READING_ENTER'),
    ('FINANCE', 'MAINTENANCE_VIEW'), ('FINANCE', 'FAULT_REPORT'), ('FINANCE', 'WORK_ORDER_APPROVE'), ('FINANCE', 'VENDOR_CONTRACT_MANAGE'),
    ('AUDITOR', 'MAINTENANCE_VIEW'),
    ('FIELD_OFFICER', 'MAINTENANCE_VIEW'), ('FIELD_OFFICER', 'FAULT_REPORT'), ('FIELD_OFFICER', 'METER_READING_ENTER'),
    ('TECHNICIAN', 'MAINTENANCE_VIEW'), ('TECHNICIAN', 'FAULT_REPORT'), ('TECHNICIAN', 'WORK_ORDER_CREATE'),
    ('TECHNICIAN', 'WORK_ORDER_EXECUTE'), ('TECHNICIAN', 'METER_READING_ENTER'),
    -- what a technician needs to find and look at the assets they work on
    ('TECHNICIAN', 'ORG_VIEW'), ('TECHNICIAN', 'BRANCH_VIEW'), ('TECHNICIAN', 'ASSET_VIEW'), ('TECHNICIAN', 'CONDITION_REPORT'),
    ('TECHNICIAN', 'MOVEMENT_VIEW'),
    ('VIEWER', 'MAINTENANCE_VIEW'), ('VIEWER', 'FAULT_REPORT')
) AS r (role_code, permission_code);
