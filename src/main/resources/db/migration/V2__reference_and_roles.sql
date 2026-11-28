-- Global reference tables (no row-level security). Seeded in V8.
-- Every table carries the base columns: id, version, created_at, created_by, updated_at, updated_by, deleted_at.

CREATE TABLE region (
    id          uuid PRIMARY KEY,
    code        text NOT NULL UNIQUE,
    name        text NOT NULL,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);

CREATE TABLE role (
    id          uuid PRIMARY KEY,
    code        text NOT NULL UNIQUE,
    name        text NOT NULL,
    is_system   boolean NOT NULL DEFAULT true,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);

CREATE TABLE permission (
    id          uuid PRIMARY KEY,
    code        text NOT NULL UNIQUE,
    description text NOT NULL,
    version     bigint NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  text,
    updated_at  timestamptz,
    updated_by  text,
    deleted_at  timestamptz
);

CREATE TABLE role_permission (
    id              uuid PRIMARY KEY,
    role_code       text NOT NULL REFERENCES role (code),
    permission_code text NOT NULL REFERENCES permission (code),
    version         bigint NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      text,
    updated_at      timestamptz,
    updated_by      text,
    deleted_at      timestamptz,
    CONSTRAINT uq_role_permission UNIQUE (role_code, permission_code)
);
