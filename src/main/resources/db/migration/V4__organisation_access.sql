-- Organisations and their branch tree, memberships, invitations. Tenant tables: row-level security on
-- organisation_id (organisation itself: on id) is switched on in V6.

CREATE TABLE organisation (
    id                  uuid PRIMARY KEY,
    code                text NOT NULL UNIQUE CHECK (code ~ '^ORG-[0-9A-HJKMNP-TV-Z]{6}$'),
    name                text NOT NULL,
    region_code         text NOT NULL REFERENCES region (code),
    city                text,
    digital_address     text,
    logo_key            text,
    registration_number text,
    tin                 text,
    verification_status text NOT NULL DEFAULT 'UNVERIFIED'
                        CHECK (verification_status IN ('UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED')),
    status              text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    mfa_policy          text NOT NULL DEFAULT 'NONE' CHECK (mfa_policy IN ('NONE', 'ADMINS', 'EVERYONE')),
    setup_progress      jsonb NOT NULL DEFAULT '{}'::jsonb,
    settings            jsonb NOT NULL DEFAULT '{}'::jsonb,
    version             bigint NOT NULL DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          text,
    updated_at          timestamptz,
    updated_by          text,
    deleted_at          timestamptz
);

CREATE TABLE branch (
    id                    uuid PRIMARY KEY,
    organisation_id       uuid NOT NULL REFERENCES organisation (id),
    parent_id             uuid,
    label                 text NOT NULL CHECK (label ~ '^b[0-9]+$'),
    path                  ltree NOT NULL,
    depth                 integer NOT NULL CHECK (depth BETWEEN 1 AND 5),
    code                  text,
    name                  text NOT NULL,
    type                  text NOT NULL CHECK (type IN ('HEAD_OFFICE', 'DIVISION', 'BRANCH', 'DEPOT', 'CAMPUS',
                                                         'CLINIC', 'SITE_OFFICE', 'OTHER')),
    region_code           text REFERENCES region (code),
    city                  text,
    digital_address       text,
    gps_lat               numeric(9, 6),
    gps_lng               numeric(9, 6),
    manager_membership_id uuid,
    phone                 text,
    status                text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'CLOSED')),
    closed_at             timestamptz,
    version               bigint NOT NULL DEFAULT 0,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            text,
    updated_at            timestamptz,
    updated_by            text,
    deleted_at            timestamptz,
    CONSTRAINT uq_branch_code UNIQUE (organisation_id, code),
    CONSTRAINT uq_branch_label UNIQUE (organisation_id, label),
    CONSTRAINT uq_branch_path UNIQUE (organisation_id, path),
    -- references between tenant rows are (organisation_id, id) pairs, so they can never cross organisations
    CONSTRAINT uq_branch_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_branch_parent FOREIGN KEY (organisation_id, parent_id) REFERENCES branch (organisation_id, id)
);
CREATE INDEX ix_branch_path ON branch USING gist (path);
CREATE INDEX ix_branch_parent ON branch (parent_id);

CREATE TABLE membership (
    id                    uuid PRIMARY KEY,
    organisation_id       uuid NOT NULL REFERENCES organisation (id),
    user_id               uuid NOT NULL REFERENCES app_user (id),
    role_code             text NOT NULL REFERENCES role (code),
    status                text NOT NULL DEFAULT 'ACTIVE'
                          CHECK (status IN ('INVITED', 'ACTIVE', 'SUSPENDED', 'REMOVED')),
    home_branch_id        uuid NOT NULL,
    branch_scope          text NOT NULL DEFAULT 'ALL' CHECK (branch_scope IN ('ALL', 'SELECTED')),
    last_active_branch_id uuid,
    joined_at             timestamptz,
    version               bigint NOT NULL DEFAULT 0,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            text,
    updated_at            timestamptz,
    updated_by            text,
    deleted_at            timestamptz,
    CONSTRAINT uq_membership_user UNIQUE (organisation_id, user_id),
    CONSTRAINT uq_membership_org_id UNIQUE (organisation_id, id),
    CONSTRAINT fk_membership_home FOREIGN KEY (organisation_id, home_branch_id) REFERENCES branch (organisation_id, id),
    CONSTRAINT fk_membership_last_active FOREIGN KEY (organisation_id, last_active_branch_id) REFERENCES branch (organisation_id, id)
);
CREATE INDEX ix_membership_user ON membership (user_id);

ALTER TABLE branch
    ADD CONSTRAINT fk_branch_manager FOREIGN KEY (organisation_id, manager_membership_id)
        REFERENCES membership (organisation_id, id);

CREATE TABLE membership_branch (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    membership_id   uuid NOT NULL,
    branch_id       uuid NOT NULL,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_membership_branch UNIQUE (membership_id, branch_id),
    CONSTRAINT fk_membership_branch_membership FOREIGN KEY (organisation_id, membership_id)
        REFERENCES membership (organisation_id, id),
    CONSTRAINT fk_membership_branch_branch FOREIGN KEY (organisation_id, branch_id) REFERENCES branch (organisation_id, id)
);

CREATE TABLE invitation (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    email           citext NOT NULL,
    role_code       text NOT NULL REFERENCES role (code),
    home_branch_id  uuid NOT NULL,
    branch_ids      uuid[] NOT NULL DEFAULT '{}',   -- extra access beyond the home branch
    token_hash      text NOT NULL UNIQUE,
    invited_by      uuid NOT NULL REFERENCES app_user (id),
    expires_at      timestamptz NOT NULL,           -- 7 days
    accepted_at     timestamptz,
    revoked_at      timestamptz,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);
ALTER TABLE invitation
    ADD CONSTRAINT fk_invitation_home FOREIGN KEY (organisation_id, home_branch_id) REFERENCES branch (organisation_id, id);
CREATE INDEX ix_invitation_org_email ON invitation (organisation_id, email);

CREATE TABLE verification_document (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    storage_key     text NOT NULL,
    type            text NOT NULL,
    submitted_at    timestamptz NOT NULL DEFAULT now(),
    reviewed_by     uuid REFERENCES platform_admin (id),
    decision        text CHECK (decision IN ('APPROVED', 'REJECTED')),
    note            text,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz
);

-- Per-organisation counters: branch labels now (b1, b2, ...), asset codes in Phase 2.
CREATE TABLE org_counter (
    id              uuid PRIMARY KEY,
    organisation_id uuid NOT NULL REFERENCES organisation (id),
    name            text NOT NULL,
    value           bigint NOT NULL DEFAULT 0,
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_org_counter UNIQUE (organisation_id, name)
);

ALTER TABLE refresh_token
    ADD CONSTRAINT fk_refresh_token_org FOREIGN KEY (organisation_id) REFERENCES organisation (id);
ALTER TABLE mfa_challenge
    ADD CONSTRAINT fk_mfa_challenge_org FOREIGN KEY (organisation_id) REFERENCES organisation (id);
