-- Phase 9, the Fleet and Transport pack's features: drivers and their licences, the fuel log, the trip log, accident
-- reports and tracker positions (the tracker ID is a field of the pack's template).
--
--   fleet_driver    a driver: a member, or someone without an account; licence number, class and expiry (reminded)
--   fleet_fuel      a fill: litres, amount, odometer, full tank or not (consumption is worked out between full fills)
--   fleet_trip      a trip: out with the start odometer, back with the end; one open trip per vehicle and per driver
--   fleet_accident  an accident: where and how, injuries, the police report, the other party, the insurance claim; it
--                   files a damage report on the vehicle (Phase 3), so the register's damage list shows it too

CREATE TABLE fleet_driver (
    id                  uuid PRIMARY KEY,
    organisation_id     uuid NOT NULL REFERENCES organisation (id),
    membership_id       uuid,
    full_name           text NOT NULL CHECK (length(full_name) BETWEEN 1 AND 160),
    phone               text CHECK (phone IS NULL OR length(phone) <= 30),
    branch_id           uuid NOT NULL,
    licence_number      text NOT NULL CHECK (length(licence_number) BETWEEN 1 AND 40),
    -- the DVLA classes: A (motorbikes), B (cars), C (light goods), D (buses), E (heavy goods), F (articulated), G, H
    licence_classes     text[] NOT NULL DEFAULT '{}',
    licence_expiry      date NOT NULL,
    medical_expiry      date,
    status              text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    notes               text CHECK (notes IS NULL OR length(notes) <= 1000),
    -- the expiry date last reminded about (a renewal moves the date, and the reminder comes again)
    licence_alerted_for date,
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz
);
CREATE UNIQUE INDEX uq_fleet_driver_licence ON fleet_driver (organisation_id, upper(licence_number)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_fleet_driver_member ON fleet_driver (organisation_id, membership_id)
    WHERE deleted_at IS NULL AND membership_id IS NOT NULL;

CREATE TABLE fleet_fuel (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    driver_id       uuid REFERENCES fleet_driver (id),
    filled_at       timestamptz NOT NULL,
    litres          numeric(10, 2) NOT NULL CHECK (litres > 0 AND litres <= 5000),
    amount          numeric(14, 2) NOT NULL CHECK (amount >= 0),
    currency        text NOT NULL DEFAULT 'GHS' CHECK (currency ~ '^[A-Z]{3}$'),
    odometer_km     numeric(12, 1) CHECK (odometer_km >= 0),
    full_tank       boolean NOT NULL DEFAULT true,
    fuel_type       text CHECK (fuel_type IS NULL OR fuel_type IN ('PETROL', 'DIESEL', 'LPG', 'CNG', 'ELECTRIC')),
    payment         text CHECK (payment IS NULL OR payment IN ('CASH', 'CARD', 'FUEL_CARD', 'ACCOUNT', 'MOBILE_MONEY')),
    station         text CHECK (station IS NULL OR length(station) <= 120),
    receipt_number  text CHECK (receipt_number IS NULL OR length(receipt_number) <= 60),
    note            text CHECK (note IS NULL OR length(note) <= 500),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);
CREATE INDEX ix_fleet_fuel_asset ON fleet_fuel (asset_id, filled_at);

CREATE TABLE fleet_trip (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    asset_id        uuid NOT NULL,
    driver_id       uuid REFERENCES fleet_driver (id),
    purpose         text NOT NULL CHECK (length(purpose) BETWEEN 1 AND 300),
    origin          text CHECK (origin IS NULL OR length(origin) <= 200),
    destination     text CHECK (destination IS NULL OR length(destination) <= 200),
    status          text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED', 'CANCELLED')),
    started_at      timestamptz NOT NULL,
    start_odometer  numeric(12, 1) CHECK (start_odometer >= 0),
    ended_at        timestamptz,
    end_odometer    numeric(12, 1) CHECK (end_odometer >= 0),
    distance_km     numeric(12, 1) CHECK (distance_km >= 0),
    note            text CHECK (note IS NULL OR length(note) <= 500),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT ck_fleet_trip_end CHECK ((status = 'CLOSED') = (ended_at IS NOT NULL)),
    CONSTRAINT ck_fleet_trip_odometer CHECK (end_odometer IS NULL OR start_odometer IS NULL OR end_odometer >= start_odometer)
);
-- one trip under way per vehicle and per driver
CREATE UNIQUE INDEX uq_fleet_trip_open_asset ON fleet_trip (asset_id) WHERE status = 'OPEN' AND deleted_at IS NULL;
CREATE UNIQUE INDEX uq_fleet_trip_open_driver ON fleet_trip (driver_id) WHERE status = 'OPEN' AND deleted_at IS NULL AND driver_id IS NOT NULL;
CREATE INDEX ix_fleet_trip_asset ON fleet_trip (asset_id, started_at);

CREATE TABLE fleet_accident (
    id                   uuid PRIMARY KEY,
    organisation_id      uuid NOT NULL REFERENCES organisation (id),
    number               text NOT NULL,
    asset_id             uuid NOT NULL,
    driver_id            uuid REFERENCES fleet_driver (id),
    occurred_at          timestamptz NOT NULL,
    location             text NOT NULL CHECK (length(location) BETWEEN 1 AND 300),
    description          text NOT NULL CHECK (length(description) BETWEEN 1 AND 4000),
    injuries             boolean NOT NULL DEFAULT false,
    injury_note          text CHECK (injury_note IS NULL OR length(injury_note) <= 1000),
    police_station       text CHECK (police_station IS NULL OR length(police_station) <= 120),
    police_report_number text CHECK (police_report_number IS NULL OR length(police_report_number) <= 60),
    third_party_name     text CHECK (third_party_name IS NULL OR length(third_party_name) <= 160),
    third_party_vehicle  text CHECK (third_party_vehicle IS NULL OR length(third_party_vehicle) <= 30),
    third_party_insurer  text CHECK (third_party_insurer IS NULL OR length(third_party_insurer) <= 120),
    third_party_phone    text CHECK (third_party_phone IS NULL OR length(third_party_phone) <= 30),
    damage_report_id     uuid,
    claim_status         text NOT NULL DEFAULT 'NONE' CHECK (claim_status IN ('NONE', 'FILED', 'APPROVED', 'SETTLED', 'REJECTED')),
    claim_number         text CHECK (claim_number IS NULL OR length(claim_number) <= 60),
    claim_amount         numeric(14, 2) CHECK (claim_amount >= 0),
    status               text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    version              bigint NOT NULL DEFAULT 0,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           text,
    updated_at           timestamptz,
    updated_by           text,
    deleted_at           timestamptz,
    CONSTRAINT uq_fleet_accident_number UNIQUE (organisation_id, number)
);
CREATE INDEX ix_fleet_accident_asset ON fleet_accident (asset_id, occurred_at);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['fleet_driver', 'fleet_fuel', 'fleet_trip', 'fleet_accident']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- the organisations with a licence to remind about (the nightly job then works inside each, its organisation bound)
CREATE FUNCTION fleet_orgs_with_licences_due(until date) RETURNS SETOF uuid
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT DISTINCT organisation_id FROM fleet_driver
WHERE status = 'ACTIVE' AND deleted_at IS NULL AND licence_expiry <= until
  AND licence_alerted_for IS DISTINCT FROM licence_expiry
$$;
REVOKE ALL ON FUNCTION fleet_orgs_with_licences_due(date) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION fleet_orgs_with_licences_due(date) TO asset_app;
    END IF;
END
$$;

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'FLEET_VIEW', 'See the fleet: drivers, fuel, trips and accidents'),
    (gen_random_uuid(), 'FLEET_LOG', 'Log fuel and trips'),
    (gen_random_uuid(), 'FLEET_MANAGE', 'Manage drivers and accident reports, import tracker positions');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'FLEET_VIEW'), ('OWNER', 'FLEET_LOG'), ('OWNER', 'FLEET_MANAGE'),
    ('ADMIN', 'FLEET_VIEW'), ('ADMIN', 'FLEET_LOG'), ('ADMIN', 'FLEET_MANAGE'),
    ('ASSET_MANAGER', 'FLEET_VIEW'), ('ASSET_MANAGER', 'FLEET_LOG'), ('ASSET_MANAGER', 'FLEET_MANAGE'),
    ('FIELD_OFFICER', 'FLEET_VIEW'), ('FIELD_OFFICER', 'FLEET_LOG'),
    ('TECHNICIAN', 'FLEET_VIEW'),
    ('FINANCE', 'FLEET_VIEW'), ('AUDITOR', 'FLEET_VIEW')
) AS r (role_code, permission_code);

INSERT INTO notification_type (key, grp, urgency, default_channels, mandatory, digestible, description) VALUES
    ('FLEET_LICENCE_EXPIRING', 'REMINDERS', 'HIGH', '{IN_APP,EMAIL}', false, true, 'A driver''s licence expires soon or has expired'),
    ('FLEET_ACCIDENT', 'MAINTENANCE', 'HIGH', '{IN_APP,EMAIL}', false, false, 'A vehicle accident was reported');
