-- Phase 9 shared block: the booking and rental calendar. A booking reserves assets (a canopy and chairs, a sound
-- system, a tractor shared between farms) for a customer or a member over a time window. It is REQUESTED, then
-- CONFIRMED (the assets are promised: no other confirmed booking may overlap), CHECKED_OUT (they are with the
-- customer: held against moves, custody and exits), RETURNED (with damage charges); or CANCELLED. Check-out and return
-- can each run an inspection of every asset (context BOOKING).

CREATE TABLE booking (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    -- BK-2026-00001, per organisation
    number                   text NOT NULL,
    status                   text NOT NULL DEFAULT 'REQUESTED'
                                 CHECK (status IN ('REQUESTED', 'CONFIRMED', 'CHECKED_OUT', 'RETURNED', 'CANCELLED')),
    branch_id                uuid NOT NULL,
    -- the customer: a third party, or a name (and phone); or a member of the organisation (internal use)
    third_party_id           uuid,
    customer_name            text CHECK (customer_name IS NULL OR length(btrim(customer_name)) BETWEEN 1 AND 160),
    customer_phone           text CHECK (customer_phone IS NULL OR length(customer_phone) <= 30),
    member_id                uuid,
    purpose                  text CHECK (purpose IS NULL OR length(purpose) <= 500),
    starts_at                timestamptz NOT NULL,
    ends_at                  timestamptz NOT NULL,
    currency                 text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    rental_amount            numeric(14, 2) NOT NULL DEFAULT 0 CHECK (rental_amount >= 0),
    deposit                  numeric(14, 2) NOT NULL DEFAULT 0 CHECK (deposit >= 0),
    damage_charges           numeric(14, 2) NOT NULL DEFAULT 0 CHECK (damage_charges >= 0),
    requested_by_membership_id uuid,
    confirmed_at             timestamptz,
    checked_out_at           timestamptz,
    checked_out_by_membership_id uuid,
    returned_at              timestamptz,
    returned_by_membership_id uuid,
    cancelled_at             timestamptz,
    note                     text CHECK (note IS NULL OR length(note) <= 2000),
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_booking_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_booking_number UNIQUE (organisation_id, number),
    CONSTRAINT ck_booking_window CHECK (starts_at < ends_at),
    CONSTRAINT ck_booking_customer CHECK (num_nonnulls(third_party_id, customer_name, member_id) >= 1),
    CONSTRAINT fk_booking_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_booking_third_party FOREIGN KEY (organisation_id, third_party_id) REFERENCES third_party (organisation_id, id)
);
CREATE INDEX ix_booking_window ON booking (organisation_id, starts_at, ends_at) WHERE deleted_at IS NULL;

CREATE TABLE booking_item (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    booking_id      uuid NOT NULL,
    asset_id        uuid NOT NULL,
    rate_per_day    numeric(14, 2) NOT NULL DEFAULT 0 CHECK (rate_per_day >= 0),
    amount          numeric(14, 2) NOT NULL DEFAULT 0 CHECK (amount >= 0),
    damage_charge   numeric(14, 2) NOT NULL DEFAULT 0 CHECK (damage_charge >= 0),
    damage_note     text CHECK (damage_note IS NULL OR length(damage_note) <= 1000),
    returned        boolean NOT NULL DEFAULT false,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_booking_item UNIQUE (organisation_id, booking_id, asset_id),
    CONSTRAINT fk_booking_item_booking FOREIGN KEY (organisation_id, booking_id) REFERENCES booking (organisation_id, id),
    CONSTRAINT fk_booking_item_asset FOREIGN KEY (organisation_id, asset_id) REFERENCES asset (organisation_id, id)
);
CREATE INDEX ix_booking_item_asset ON booking_item (organisation_id, asset_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['booking', 'booking_item']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'BOOKING_MANAGE', 'Book assets for customers and members, check them out and take them back');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES ('OWNER', 'BOOKING_MANAGE'), ('ADMIN', 'BOOKING_MANAGE'), ('ASSET_MANAGER', 'BOOKING_MANAGE'),
             ('FIELD_OFFICER', 'BOOKING_MANAGE')) AS r (role_code, permission_code);
