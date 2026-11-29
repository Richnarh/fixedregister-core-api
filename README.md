# asset-api

The API of the fixed asset register: Spring Boot 4 on Java 25, PostgreSQL 16, Flyway. This is the start of
Phase 0 and 1 (foundations and core platform) of the technical spec.

## What is in place

- Project layout and conventions carried over from the Bluekios API: `ApiError` / `ApiExceptionHandler`,
  `ApiResponse`, `CrudService`, `QueryBuilder`, `Pagination` / `PagedResult`, `BaseModel` / `Auditable`
  entities, `EmailService`.
- Flyway V1–V8: extensions, reference data and roles, identity, organisations and access, audit / support /
  idempotency, row-level security, grants, seed data (16 regions, 7 roles, Phase 1 permissions).
- Tenant isolation: PostgreSQL row-level security on every tenant table, the tenant set on every transaction,
  and Hibernate's tenant filter as a second guard.
- Sign-up (organisation, Head office branch, Owner), sign-in with lockout, RS256 access tokens, rotating refresh
  tokens with reuse detection, sign-out, organisation switch, email verification, sessions.
- `/me`, `/organisation`, the branch tree (create, edit, move, close, reopen; tree and paged views; branch scope),
  `/roles`, `/reference/regions`.

Not yet: Google and Apple sign-in, password reset, phone and 2FA, members and invitations, support grants,
platform admin, idempotency keys, rate limits per IP, the generic audit listener. See the spec's six-week plan.

## Run locally

1. PostgreSQL 16 on localhost:5432. Create the database and roles once:
   `psql -U postgres -f scripts/db/create-roles.sql`
2. Optional: Mailpit on localhost:1025 to catch email (codes are also logged with the `local` profile).
3. `./mvnw spring-boot:run` (JDK 25). The API is on http://localhost:8080/api/v1, Swagger UI on
   http://localhost:8080/api/v1/swagger-ui.html.

## Test

`./mvnw verify`. The tests start an embedded PostgreSQL 16, run every migration and connect as `asset_app`, so
row-level security is always exercised. `RowLevelSecurityTest` and `ApiFlowTest` are release blockers.

## Deploy

A JAR under systemd behind Nginx on Ubuntu 24.04: `deploy/README.md` covers the server set-up (`deploy/setup-server.sh`:
Temurin 25, Nginx with TLS and security headers, ufw, journald), releases and rollback, logs, and the nightly
encrypted, off-site `pg_dump` with its quarterly restore test. CI deploys to staging from `.github/workflows/api.yml`.
