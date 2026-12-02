-- Phase 6 (owed): a store count, the stock-take screen in parts mode. A count lists the store's parts; each line keeps
-- what the store held when the part was counted and what was counted; closing posts the differences as ADJUST
-- movements (part_movement), so stock moving during the count is never counted twice.

CREATE TABLE store_count (
    id                       uuid PRIMARY KEY,
    organisation_id          uuid NOT NULL REFERENCES organisation (id),
    -- SC-2026-00001, per organisation
    number                   text NOT NULL,
    name                     text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    store_id                 uuid NOT NULL,
    status                   text NOT NULL DEFAULT 'DRAFT'
                                 CHECK (status IN ('DRAFT', 'COUNTING', 'RECONCILING', 'CLOSED', 'CANCELLED')),
    note                     text CHECK (note IS NULL OR length(note) <= 1000),
    started_at               timestamptz,
    started_by_membership_id uuid,
    counted_at               timestamptz,
    closed_at                timestamptz,
    closed_by_membership_id  uuid,
    version                  bigint NOT NULL DEFAULT 0,
    created_at               timestamptz NOT NULL DEFAULT now(),
    created_by               text,
    updated_at               timestamptz,
    updated_by               text,
    deleted_at               timestamptz,
    CONSTRAINT uq_store_count_org_id UNIQUE (organisation_id, id),
    CONSTRAINT uq_store_count_number UNIQUE (organisation_id, number),
    CONSTRAINT fk_store_count_store FOREIGN KEY (organisation_id, store_id) REFERENCES store (organisation_id, id)
);
-- one count under way per store
CREATE UNIQUE INDEX uq_store_count_open ON store_count (organisation_id, store_id)
    WHERE status IN ('COUNTING', 'RECONCILING') AND deleted_at IS NULL;

CREATE TABLE store_count_line (
    id                     uuid PRIMARY KEY,
    organisation_id        uuid NOT NULL REFERENCES organisation (id),
    count_id               uuid NOT NULL,
    part_id                uuid NOT NULL,
    -- on hand when the count started, then when the part was counted
    expected               numeric(14, 3) NOT NULL DEFAULT 0 CHECK (expected >= 0),
    counted                numeric(14, 3) CHECK (counted >= 0),
    counted_at             timestamptz,
    counted_by_membership_id uuid,
    -- ADJUST (the difference posted) or IGNORE (left as it is, with a note)
    resolution             text CHECK (resolution IN ('ADJUST', 'IGNORE')),
    resolution_note        text CHECK (resolution_note IS NULL OR length(resolution_note) <= 500),
    movement_id            uuid,
    version                bigint NOT NULL DEFAULT 0,
    created_at             timestamptz NOT NULL DEFAULT now(),
    created_by             text,
    updated_at             timestamptz,
    updated_by             text,
    deleted_at             timestamptz,
    CONSTRAINT uq_store_count_line UNIQUE (organisation_id, count_id, part_id),
    CONSTRAINT fk_store_count_line_count FOREIGN KEY (organisation_id, count_id) REFERENCES store_count (organisation_id, id),
    CONSTRAINT fk_store_count_line_part FOREIGN KEY (organisation_id, part_id) REFERENCES part (organisation_id, id)
);
CREATE INDEX ix_store_count_line_count ON store_count_line (organisation_id, count_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['store_count', 'store_count_line']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;
