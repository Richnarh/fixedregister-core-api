-- Phase 7 Part A foundation: finance, depreciation and disposal. Two books per capitalised asset: an accounting book
-- (IAS 16 or IPSAS 17) depreciated by monthly runs, and a tax book (GRA capital allowances) computed yearly per pool.
-- Every table is a tenant table with RLS, except gra_class_rate (global, versioned reference data).

-- ---- settings: one row per organisation (defaults when there is none)
CREATE TABLE finance_settings (
    id                  uuid PRIMARY KEY,
    organisation_id     uuid NOT NULL REFERENCES organisation (id),
    framework           text NOT NULL DEFAULT 'IAS16' CHECK (framework IN ('IAS16', 'IPSAS17')),
    fy_start_month      integer NOT NULL DEFAULT 1 CHECK (fy_start_month BETWEEN 1 AND 12),
    cap_threshold       numeric(14, 2) NOT NULL DEFAULT 1000 CHECK (cap_threshold >= 0),
    convention          text NOT NULL DEFAULT 'MID_MONTH' CHECK (convention IN ('MID_MONTH', 'FULL_MONTH', 'DAILY')),
    currency            text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    -- the person who prepared a run may not post it
    four_eyes           boolean NOT NULL DEFAULT false,
    -- tax options to confirm with an adviser: off by default
    vehicle_cost_cap    numeric(14, 2) CHECK (vehicle_cost_cap > 0),
    part_year_apportion boolean NOT NULL DEFAULT false,
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz,
    CONSTRAINT uq_finance_settings_org UNIQUE (organisation_id)
);

-- ---- the books (one of each type per organisation, made when first needed)
CREATE TABLE book (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    type            text NOT NULL CHECK (type IN ('ACCOUNTING', 'TAX')),
    name            text NOT NULL,
    active          boolean NOT NULL DEFAULT true,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_book_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_book_type UNIQUE (organisation_id, type)
);

-- a category's finance defaults (the accountant overrides them per asset)
CREATE TABLE category_finance (
    id               uuid PRIMARY KEY,
    organisation_id  uuid NOT NULL REFERENCES organisation (id),
    category_id      uuid NOT NULL,
    method           text NOT NULL DEFAULT 'STRAIGHT_LINE'
                         CHECK (method IN ('STRAIGHT_LINE', 'REDUCING_BALANCE', 'UNITS_OF_PRODUCTION', 'NONE')),
    -- reducing balance: the annual rate, %
    annual_rate      numeric(6, 3) CHECK (annual_rate > 0 AND annual_rate <= 100),
    life_months      integer CHECK (life_months BETWEEN 1 AND 1200),
    residual_percent numeric(6, 3) NOT NULL DEFAULT 0 CHECK (residual_percent >= 0 AND residual_percent < 100),
    -- units of production: the meter field and the units expected over the life
    meter_field_key  text CHECK (meter_field_key IS NULL OR meter_field_key ~ '^[a-z][a-z0-9_]{1,39}$'),
    total_units      numeric(14, 2) CHECK (total_units > 0),
    gra_class        text NOT NULL DEFAULT 'CLASS_3' CHECK (gra_class IN ('CLASS_1', 'CLASS_2', 'CLASS_3', 'CLASS_4', 'CLASS_5', 'MINING', 'PETROLEUM', 'NONE')),
    measurement      text NOT NULL DEFAULT 'COST' CHECK (measurement IN ('COST', 'REVALUATION')),
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_category_finance UNIQUE (organisation_id, category_id),
    CONSTRAINT fk_category_finance_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id)
);

-- ---- tax pools (one per GRA class; mining and petroleum: one per operation)
CREATE TABLE tax_pool (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    gra_class       text NOT NULL CHECK (gra_class IN ('CLASS_1', 'CLASS_2', 'CLASS_3', 'CLASS_4', 'CLASS_5', 'MINING', 'PETROLEUM')),
    operation       text CHECK (operation IS NULL OR length(btrim(operation)) BETWEEN 1 AND 120),
    name            text NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_tax_pool_org_id UNIQUE (organisation_id, id)
);
CREATE UNIQUE INDEX uq_tax_pool_class ON tax_pool (organisation_id, gra_class, COALESCE(operation, '')) WHERE deleted_at IS NULL;

-- ---- each asset's record in a book
CREATE TABLE asset_book (
    id                  uuid PRIMARY KEY,
    organisation_id     uuid NOT NULL REFERENCES organisation (id),
    asset_id            uuid NOT NULL,
    book_id             uuid NOT NULL,
    capitalised         boolean NOT NULL DEFAULT true,
    cost                numeric(16, 2) NOT NULL DEFAULT 0 CHECK (cost >= 0),
    in_service_date     date,
    method              text NOT NULL DEFAULT 'STRAIGHT_LINE'
                            CHECK (method IN ('STRAIGHT_LINE', 'REDUCING_BALANCE', 'UNITS_OF_PRODUCTION', 'NONE', 'POOL')),
    annual_rate         numeric(6, 3) CHECK (annual_rate > 0 AND annual_rate <= 100),
    life_months         integer CHECK (life_months BETWEEN 1 AND 1200),
    residual            numeric(16, 2) NOT NULL DEFAULT 0 CHECK (residual >= 0),
    meter_field_key     text,
    total_units         numeric(14, 2) CHECK (total_units > 0),
    units_used          numeric(14, 2) NOT NULL DEFAULT 0,
    -- the meter reading the units count from
    units_base          numeric(14, 2),
    accumulated         numeric(16, 2) NOT NULL DEFAULT 0 CHECK (accumulated >= 0),
    impairment          numeric(16, 2) NOT NULL DEFAULT 0 CHECK (impairment >= 0),
    nbv                 numeric(16, 2) NOT NULL DEFAULT 0,
    months_charged      integer NOT NULL DEFAULT 0 CHECK (months_charged >= 0),
    -- the last month depreciated (its first day); null before the first charge
    depreciated_to      date,
    measurement         text NOT NULL DEFAULT 'COST' CHECK (measurement IN ('COST', 'REVALUATION')),
    revaluation_surplus numeric(16, 2) NOT NULL DEFAULT 0 CHECK (revaluation_surplus >= 0),
    -- revaluation decreases taken to the income statement (a later increase reverses them there first)
    revaluation_expensed numeric(16, 2) NOT NULL DEFAULT 0 CHECK (revaluation_expensed >= 0),
    gra_class           text CHECK (gra_class IN ('CLASS_1', 'CLASS_2', 'CLASS_3', 'CLASS_4', 'CLASS_5', 'MINING', 'PETROLEUM', 'NONE')),
    pool_id             uuid,
    status              text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INCOMPLETE', 'FULLY_DEPRECIATED', 'DISPOSED')),
    disposed_on         date,
    -- changed by hand before the first charge: the register no longer overwrites it
    overridden          boolean NOT NULL DEFAULT false,
    -- the net book value as if never impaired (an impairment reversal may not take it higher: IAS 36)
    shadow_nbv          numeric(16, 2),
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz,
    CONSTRAINT uq_asset_book_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_asset_book UNIQUE (organisation_id, asset_id, book_id),
    CONSTRAINT fk_asset_book_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id),
    CONSTRAINT fk_asset_book_book FOREIGN KEY (organisation_id, book_id) REFERENCES book (organisation_id, id),
    CONSTRAINT fk_asset_book_pool FOREIGN KEY (organisation_id, pool_id) REFERENCES tax_pool (organisation_id, id)
);
CREATE INDEX ix_asset_book_book ON asset_book (organisation_id, book_id, status);

-- ---- periods and runs
CREATE TABLE period (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    book_id         uuid NOT NULL,
    year            integer NOT NULL CHECK (year BETWEEN 1900 AND 2999),
    month           integer NOT NULL CHECK (month BETWEEN 1 AND 12),
    status          text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    closed_at       timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_period_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_period UNIQUE (organisation_id, book_id, year, month),
    CONSTRAINT fk_period_book FOREIGN KEY (organisation_id, book_id) REFERENCES book (organisation_id, id)
);

CREATE TABLE depreciation_run (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    book_id                    uuid NOT NULL,
    period_id                  uuid NOT NULL,
    year                       integer NOT NULL,
    month                      integer NOT NULL CHECK (month BETWEEN 1 AND 12),
    number                     text NOT NULL,
    status                     text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'REVIEWED', 'POSTED', 'REVERSED')),
    total                      numeric(16, 2) NOT NULL DEFAULT 0,
    line_count                 integer NOT NULL DEFAULT 0,
    prepared_by_membership_id  uuid,
    reviewed_by_membership_id  uuid,
    posted_by_membership_id    uuid,
    prepared_at                timestamptz,
    reviewed_at                timestamptz,
    posted_at                  timestamptz,
    reversed_at                timestamptz,
    reversal_reason            text CHECK (reversal_reason IS NULL OR length(reversal_reason) <= 1000),
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_depreciation_run_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_depreciation_run_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_depreciation_run_book FOREIGN KEY (organisation_id, book_id) REFERENCES book (organisation_id, id),
    CONSTRAINT fk_depreciation_run_period FOREIGN KEY (organisation_id, period_id) REFERENCES period (organisation_id, id)
);
-- one run per book and month (a reversed one leaves room for the next)
CREATE UNIQUE INDEX uq_depreciation_run_period ON depreciation_run (organisation_id, book_id, year, month)
    WHERE status <> 'REVERSED' AND deleted_at IS NULL;

CREATE TABLE depreciation_line (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    run_id               uuid NOT NULL,
    asset_id             uuid NOT NULL,
    asset_book_id        uuid NOT NULL,
    branch_id            uuid,
    category_id          uuid,
    kind                 text NOT NULL CHECK (kind IN ('REGULAR', 'CATCH_UP', 'FINAL')),
    months               integer NOT NULL CHECK (months >= 1),
    amount               numeric(16, 2) NOT NULL CHECK (amount >= 0),
    units                numeric(14, 2),
    nbv_before           numeric(16, 2) NOT NULL,
    nbv_after            numeric(16, 2) NOT NULL,
    -- the asset book as it was when drafted: a change since makes the draft stale
    asset_book_version   bigint NOT NULL,
    shadow_before        numeric(16, 2),
    shadow_after         numeric(16, 2),
    depreciated_to_before date,
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT fk_depreciation_line_run FOREIGN KEY (organisation_id, run_id) REFERENCES depreciation_run (organisation_id, id),
    CONSTRAINT fk_depreciation_line_book FOREIGN KEY (organisation_id, asset_book_id) REFERENCES asset_book (organisation_id, id)
);
CREATE INDEX ix_depreciation_line_run ON depreciation_line (organisation_id, run_id);
CREATE INDEX ix_depreciation_line_asset ON depreciation_line (organisation_id, asset_id);

-- ---- value adjustments (append-only)
CREATE TABLE value_adjustment (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    asset_id                 uuid NOT NULL,
    book_id                  uuid NOT NULL,
    asset_book_id            uuid NOT NULL,
    type                     text NOT NULL CHECK (type IN ('ADDITION', 'REVALUATION', 'IMPAIRMENT', 'IMPAIRMENT_REVERSAL', 'ESTIMATE_CHANGE',
                                                           'OPENING_BALANCE')),
    amount                   numeric(16, 2),
    new_value                numeric(16, 2),
    old_values               jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(old_values) = 'object'),
    new_values               jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(new_values) = 'object'),
    effective_date           date NOT NULL,
    valuer                   text CHECK (valuer IS NULL OR length(valuer) <= 200),
    reason                   text CHECK (reason IS NULL OR length(reason) <= 2000),
    -- where it came from: by hand, a work order marked as an improvement, an opening balance import
    source_type              text,
    source_id                uuid,
    created_by_membership_id uuid,
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_value_adjustment_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_value_adjustment_book FOREIGN KEY (organisation_id, asset_book_id) REFERENCES asset_book (organisation_id, id)
);
CREATE INDEX ix_value_adjustment_asset ON value_adjustment (organisation_id, asset_id, effective_date);
CREATE UNIQUE INDEX uq_value_adjustment_source ON value_adjustment (organisation_id, book_id, source_type, source_id)
    WHERE source_id IS NOT NULL;

-- ---- GRA capital allowance rates: global, versioned (a change in law is a new row)
CREATE TABLE gra_class_rate (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    gra_class   text NOT NULL CHECK (gra_class IN ('CLASS_1', 'CLASS_2', 'CLASS_3', 'CLASS_4', 'CLASS_5', 'MINING', 'PETROLEUM')),
    description text NOT NULL,
    rate        numeric(6, 3),
    method      text NOT NULL CHECK (method IN ('REDUCING_BALANCE', 'STRAIGHT_LINE', 'USEFUL_LIFE')),
    pooled      boolean NOT NULL,
    valid_from  date NOT NULL,
    valid_to    date,
    CONSTRAINT ck_gra_class_rate_period CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
INSERT INTO gra_class_rate (gra_class, description, rate, method, pooled, valid_from) VALUES
    ('CLASS_1', 'Computers and data-handling equipment', 40, 'REDUCING_BALANCE', true, '2016-01-01'),
    ('CLASS_2', 'Motor vehicles, earth-moving equipment, heavy trucks, trailers, manufacturing plant and machinery', 30,
     'REDUCING_BALANCE', true, '2016-01-01'),
    ('CLASS_3', 'Office furniture, fixtures and equipment; other depreciable assets', 20, 'REDUCING_BALANCE', true, '2016-01-01'),
    ('CLASS_4', 'Buildings and permanent structures', 10, 'STRAIGHT_LINE', false, '2016-01-01'),
    ('CLASS_5', 'Intangible assets', NULL, 'USEFUL_LIFE', false, '2016-01-01'),
    ('MINING', 'Assets of a mining operation', 20, 'STRAIGHT_LINE', true, '2016-01-01'),
    ('PETROLEUM', 'Assets of a petroleum operation', 20, 'STRAIGHT_LINE', true, '2016-01-01');

CREATE TABLE tax_pool_year (
    id                uuid PRIMARY KEY,
    organisation_id   uuid NOT NULL REFERENCES organisation (id),
    pool_id           uuid NOT NULL,
    year              integer NOT NULL CHECK (year BETWEEN 1900 AND 2999),
    opening_wdv       numeric(16, 2) NOT NULL DEFAULT 0,
    additions         numeric(16, 2) NOT NULL DEFAULT 0,
    disposal_proceeds numeric(16, 2) NOT NULL DEFAULT 0,
    allowance         numeric(16, 2) NOT NULL DEFAULT 0,
    balancing_charge  numeric(16, 2) NOT NULL DEFAULT 0,
    closing_wdv       numeric(16, 2) NOT NULL DEFAULT 0,
    -- the opening written-down value came from an import, not from last year's computation
    opening_imported  boolean NOT NULL DEFAULT false,
    status            text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'FINAL')),
    computed_at       timestamptz,
    finalised_at      timestamptz,
    finalised_by_membership_id uuid,
    version           bigint NOT NULL DEFAULT 0,
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        text,
    updated_at        timestamptz,
    updated_by        text,
    deleted_at        timestamptz,
    CONSTRAINT uq_tax_pool_year UNIQUE (organisation_id, pool_id, year),
    CONSTRAINT fk_tax_pool_year_pool FOREIGN KEY (organisation_id, pool_id) REFERENCES tax_pool (organisation_id, id)
);

-- ---- disposals
CREATE TABLE disposal (
    id                         uuid PRIMARY KEY,
    organisation_id            uuid NOT NULL REFERENCES organisation (id),
    number                     text NOT NULL,
    status                     text NOT NULL DEFAULT 'DRAFT'
                                   CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'EXECUTED', 'CANCELLED')),
    source_type                text CHECK (source_type IN ('ASSET', 'WORK_ORDER', 'EXIT', 'TRANSFER')),
    source_id                  uuid,
    reason                     text NOT NULL CHECK (length(btrim(reason)) BETWEEN 1 AND 2000),
    method                     text NOT NULL CHECK (method IN ('SALE', 'AUCTION', 'SCRAP', 'DONATION', 'TRADE_IN', 'WRITE_OFF', 'DESTROYED',
                                                               'TRANSFER')),
    estimated_proceeds         numeric(16, 2) CHECK (estimated_proceeds >= 0),
    actual_proceeds            numeric(16, 2) CHECK (actual_proceeds >= 0),
    costs                      numeric(16, 2) CHECK (costs >= 0),
    currency                   text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    buyer                      text CHECK (buyer IS NULL OR length(buyer) <= 200),
    disposal_date              date,
    movement_id                uuid,
    -- extra approval steps by sector: {"board": true, "trustees": false, "donor": "..."}
    approval_extra             jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(approval_extra) = 'object'),
    certificate_key            text,
    branch_id                  uuid,
    requested_by_membership_id uuid,
    executed_at                timestamptz,
    cancel_reason              text CHECK (cancel_reason IS NULL OR length(cancel_reason) <= 1000),
    version                    bigint NOT NULL DEFAULT 0,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    created_by                 text,
    updated_at                 timestamptz,
    updated_by                 text,
    deleted_at                 timestamptz,
    CONSTRAINT uq_disposal_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_disposal_number UNIQUE (organisation_id, number)
);

CREATE TABLE disposal_item (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    disposal_id          uuid NOT NULL,
    asset_id             uuid NOT NULL,
    proceeds_share       numeric(16, 2) CHECK (proceeds_share >= 0),
    nbv_at_disposal      numeric(16, 2),
    gain_loss_accounting numeric(16, 2),
    tax_proceeds         numeric(16, 2),
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT uq_disposal_item UNIQUE (organisation_id, disposal_id, asset_id),
    CONSTRAINT fk_disposal_item_disposal FOREIGN KEY (organisation_id, disposal_id) REFERENCES disposal (organisation_id, id),
    CONSTRAINT fk_disposal_item_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);

-- ---- the general ledger: account mapping, journal lines, exports
CREATE TABLE gl_mapping (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    -- null: the organisation's default
    category_id              uuid,
    asset_cost               text,
    accumulated_depreciation text,
    depreciation_expense     text,
    disposal_gain_loss       text,
    revaluation_surplus      text,
    impairment_loss          text,
    proceeds_clearing        text,
    retained_earnings        text,
    -- {"<branchId>": "CC-ACCRA", ...}
    cost_centre_by_branch    jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(cost_centre_by_branch) = 'object'),
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT fk_gl_mapping_category FOREIGN KEY (organisation_id, category_id) REFERENCES asset_category (organisation_id, id)
);
CREATE UNIQUE INDEX uq_gl_mapping_category ON gl_mapping (organisation_id, COALESCE(category_id, '00000000-0000-0000-0000-000000000000'::uuid))
    WHERE deleted_at IS NULL;

CREATE TABLE journal_export (
    id                    uuid PRIMARY KEY,
    organisation_id       uuid NOT NULL REFERENCES organisation (id),
    number                text NOT NULL,
    period_from           date NOT NULL,
    period_to             date NOT NULL,
    format                text NOT NULL DEFAULT 'CSV' CHECK (format IN ('CSV')),
    file_key              text,
    line_count            integer NOT NULL DEFAULT 0,
    total_debit           numeric(16, 2) NOT NULL DEFAULT 0,
    exported_by_membership_id uuid,
    version               bigint NOT NULL DEFAULT 0,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            text,
    updated_at            timestamptz,
    updated_by            text,
    deleted_at            timestamptz,
    CONSTRAINT uq_journal_export_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_journal_export_number UNIQUE (organisation_id, number)
);

CREATE TABLE journal_line (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    -- RUN, RUN_REVERSAL, ADDITION, REVALUATION, IMPAIRMENT, IMPAIRMENT_REVERSAL, DISPOSAL, OPENING_BALANCE
    source_type     text NOT NULL CHECK (source_type ~ '^[A-Z][A-Z_]{2,39}$'),
    source_id       uuid NOT NULL,
    line_date       date NOT NULL,
    -- which mapped account the line is for (ASSET_COST, ...): the account code is resolved when it is written
    account_role    text NOT NULL,
    account         text,
    debit           numeric(16, 2) NOT NULL DEFAULT 0 CHECK (debit >= 0),
    credit          numeric(16, 2) NOT NULL DEFAULT 0 CHECK (credit >= 0),
    branch_id       uuid,
    cost_centre     text,
    asset_id        uuid,
    category_id     uuid,
    reference       text,
    description     text,
    export_id       uuid,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_journal_line_side CHECK ((debit = 0) <> (credit = 0)),
    CONSTRAINT fk_journal_line_export FOREIGN KEY (organisation_id, export_id) REFERENCES journal_export (organisation_id, id)
);
CREATE INDEX ix_journal_line_date ON journal_line (organisation_id, line_date) WHERE export_id IS NULL;
CREATE INDEX ix_journal_line_source ON journal_line (organisation_id, source_type, source_id);

-- ---- row-level security
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['finance_settings', 'book', 'category_finance', 'tax_pool', 'asset_book', 'period', 'depreciation_run',
                             'depreciation_line', 'value_adjustment', 'tax_pool_year', 'disposal', 'disposal_item', 'gl_mapping',
                             'journal_export', 'journal_line']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        -- value adjustments are history; the GRA rates are reference data the app only reads
        REVOKE UPDATE, DELETE, TRUNCATE ON value_adjustment FROM asset_app;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON gra_class_rate FROM asset_app;
        GRANT SELECT ON gra_class_rate TO asset_app;
    END IF;
END
$$;

-- ---- files on value adjustments (the valuer's report) and disposals (receipts, certificates)
ALTER TABLE media DROP CONSTRAINT media_target_type_check;
ALTER TABLE media ADD CONSTRAINT media_target_type_check
    CHECK (target_type IN ('asset', 'asset_event', 'movement', 'work_order', 'fault_request', 'service_contract', 'value_adjustment',
                           'disposal'));

-- ---- disposals go through the approval levels
ALTER TABLE approval_rule DROP CONSTRAINT approval_rule_subject_type_check;
ALTER TABLE approval_rule ADD CONSTRAINT approval_rule_subject_type_check
    CHECK (subject_type IN ('MOVEMENT', 'EXIT', 'WORK_ORDER', 'DISPOSAL'));
ALTER TABLE approval DROP CONSTRAINT approval_subject_type_check;
ALTER TABLE approval ADD CONSTRAINT approval_subject_type_check CHECK (subject_type IN ('MOVEMENT', 'EXIT', 'WORK_ORDER', 'DISPOSAL'));

-- ---- permissions
INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'FINANCE_VIEW', 'View books, runs, adjustments, pools and journals'),
    (gen_random_uuid(), 'FINANCE_SETTINGS', 'Set the framework, year start, threshold, convention and account mapping'),
    (gen_random_uuid(), 'DEPRECIATION_RUN', 'Draft and review depreciation runs'),
    (gen_random_uuid(), 'DEPRECIATION_POST', 'Post and reverse depreciation runs and close periods'),
    (gen_random_uuid(), 'VALUE_ADJUST', 'Record additions, revaluations, impairments and estimate changes'),
    (gen_random_uuid(), 'DISPOSAL_REQUEST', 'Request a disposal'),
    (gen_random_uuid(), 'DISPOSAL_APPROVE', 'Approve disposals through the approval levels'),
    (gen_random_uuid(), 'DISPOSAL_EXECUTE', 'Carry out an approved disposal'),
    (gen_random_uuid(), 'GL_EXPORT', 'Export journals'),
    (gen_random_uuid(), 'OPENING_BALANCE_IMPORT', 'Import opening balances');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'FINANCE_VIEW'), ('OWNER', 'FINANCE_SETTINGS'), ('OWNER', 'DEPRECIATION_RUN'), ('OWNER', 'DEPRECIATION_POST'),
    ('OWNER', 'VALUE_ADJUST'), ('OWNER', 'DISPOSAL_REQUEST'), ('OWNER', 'DISPOSAL_APPROVE'), ('OWNER', 'DISPOSAL_EXECUTE'),
    ('OWNER', 'GL_EXPORT'), ('OWNER', 'OPENING_BALANCE_IMPORT'),
    ('ADMIN', 'FINANCE_VIEW'), ('ADMIN', 'DISPOSAL_REQUEST'), ('ADMIN', 'DISPOSAL_APPROVE'), ('ADMIN', 'DISPOSAL_EXECUTE'),
    ('ASSET_MANAGER', 'FINANCE_VIEW'), ('ASSET_MANAGER', 'DISPOSAL_REQUEST'), ('ASSET_MANAGER', 'DISPOSAL_EXECUTE'),
    ('FINANCE', 'FINANCE_VIEW'), ('FINANCE', 'FINANCE_SETTINGS'), ('FINANCE', 'DEPRECIATION_RUN'), ('FINANCE', 'DEPRECIATION_POST'),
    ('FINANCE', 'VALUE_ADJUST'), ('FINANCE', 'DISPOSAL_REQUEST'), ('FINANCE', 'DISPOSAL_APPROVE'), ('FINANCE', 'DISPOSAL_EXECUTE'),
    ('FINANCE', 'GL_EXPORT'), ('FINANCE', 'OPENING_BALANCE_IMPORT'),
    ('AUDITOR', 'FINANCE_VIEW')
) AS r (role_code, permission_code);
