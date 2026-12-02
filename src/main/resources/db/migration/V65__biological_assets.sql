-- Phase 9 shared block: biological assets (IAS 41). A group is a flock, a herd, a pond of fish, a block of crops or
-- trees, counted in units (head, birds, kg, trees). Its quantity moves by births, purchases, deaths, sales, culls,
-- transfers between groups, harvests and count adjustments (each a movement row); periodic counts compare what was
-- counted with the quantity held; valuations measure the group at fair value less costs to sell, the change being the
-- gain or loss of the period (handed to the books through BiologicalValueListener).

CREATE TABLE bio_group (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    code                 text NOT NULL CHECK (length(btrim(code)) BETWEEN 1 AND 40),
    name                 text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    kind                 text NOT NULL CHECK (kind IN ('LIVESTOCK', 'POULTRY', 'FISH', 'CROP', 'TREE', 'OTHER')),
    species              text CHECK (species IS NULL OR length(species) <= 80),
    unit                 text NOT NULL DEFAULT 'head' CHECK (length(btrim(unit)) BETWEEN 1 AND 20),
    branch_id            uuid NOT NULL,
    location_id          uuid,
    sector_code          text,
    quantity             numeric(14, 3) NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    -- the last valuation: price per unit, costs to sell, and the fair value less costs to sell
    price_per_unit       numeric(14, 2),
    cost_to_sell_percent numeric(5, 2) CHECK (cost_to_sell_percent IS NULL OR cost_to_sell_percent BETWEEN 0 AND 100),
    fair_value           numeric(16, 2) NOT NULL DEFAULT 0,
    valued_on            date,
    started_on           date NOT NULL,
    status               text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    note                 text CHECK (note IS NULL OR length(note) <= 1000),
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT uq_bio_group_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_bio_group_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_bio_group_location FOREIGN KEY (organisation_id, location_id) REFERENCES location (organisation_id, id)
);
CREATE UNIQUE INDEX uq_bio_group_code ON bio_group (organisation_id, upper(code)) WHERE deleted_at IS NULL;

CREATE TABLE bio_movement (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    group_id               uuid NOT NULL,
    kind                   text NOT NULL CHECK (kind IN ('OPENING', 'BIRTH', 'PURCHASE', 'DEATH', 'SALE', 'CULL', 'TRANSFER_IN', 'TRANSFER_OUT',
                                                         'HARVEST', 'COUNT_ADJUST')),
    -- signed: what the group's quantity changed by
    quantity               numeric(14, 3) NOT NULL CHECK (quantity <> 0),
    moved_on               date NOT NULL,
    unit_price             numeric(14, 2) CHECK (unit_price IS NULL OR unit_price >= 0),
    amount                 numeric(16, 2) CHECK (amount IS NULL OR amount >= 0),
    counterparty           text CHECK (counterparty IS NULL OR length(counterparty) <= 160),
    reason                 text CHECK (reason IS NULL OR length(reason) <= 500),
    counterpart_group_id   uuid,
    quantity_after         numeric(14, 3) NOT NULL CHECK (quantity_after >= 0),
    by_membership_id       uuid,
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT uq_bio_movement_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_bio_movement_group FOREIGN KEY (organisation_id, group_id) REFERENCES bio_group (organisation_id, id)
);
CREATE INDEX ix_bio_movement_group ON bio_movement (organisation_id, group_id, moved_on);

CREATE TABLE bio_count (
    id               uuid PRIMARY KEY,
    organisation_id  uuid NOT NULL REFERENCES organisation (id),
    group_id         uuid NOT NULL,
    counted_on       date NOT NULL,
    expected         numeric(14, 3) NOT NULL,
    counted          numeric(14, 3) NOT NULL CHECK (counted >= 0),
    movement_id      uuid,
    note             text CHECK (note IS NULL OR length(note) <= 1000),
    by_membership_id uuid,
    version          bigint NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       text,
    updated_at       timestamptz,
    updated_by       text,
    deleted_at       timestamptz,
    CONSTRAINT uq_bio_count_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_bio_count_group FOREIGN KEY (organisation_id, group_id) REFERENCES bio_group (organisation_id, id)
);

CREATE TABLE bio_valuation (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    group_id             uuid NOT NULL,
    valued_on            date NOT NULL,
    quantity             numeric(14, 3) NOT NULL,
    price_per_unit       numeric(14, 2) NOT NULL CHECK (price_per_unit >= 0),
    cost_to_sell_percent numeric(5, 2) NOT NULL DEFAULT 0 CHECK (cost_to_sell_percent BETWEEN 0 AND 100),
    fair_value           numeric(16, 2) NOT NULL,
    previous_value       numeric(16, 2) NOT NULL,
    -- the gain (or loss, negative) of the period: this value less the previous, less what was bought, plus what left
    gain_loss            numeric(16, 2) NOT NULL,
    source               text CHECK (source IS NULL OR length(source) <= 160),
    note                 text CHECK (note IS NULL OR length(note) <= 1000),
    by_membership_id     uuid,
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT uq_bio_valuation_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_bio_valuation_group FOREIGN KEY (organisation_id, group_id) REFERENCES bio_group (organisation_id, id)
);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['bio_group', 'bio_movement', 'bio_count', 'bio_valuation']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'BIOLOGICAL_MANAGE', 'Keep biological asset groups: births, deaths, sales, transfers and counts'),
    (gen_random_uuid(), 'BIOLOGICAL_VALUE', 'Value biological assets at fair value less costs to sell');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'BIOLOGICAL_MANAGE'), ('OWNER', 'BIOLOGICAL_VALUE'), ('ADMIN', 'BIOLOGICAL_MANAGE'), ('ADMIN', 'BIOLOGICAL_VALUE'),
    ('ASSET_MANAGER', 'BIOLOGICAL_MANAGE'), ('FIELD_OFFICER', 'BIOLOGICAL_MANAGE'), ('FINANCE', 'BIOLOGICAL_VALUE')) AS r (role_code, permission_code);
