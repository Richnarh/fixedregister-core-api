# Point Register API (asset-api): notes for coding sessions

Spring Boot 4 / Java 25 / PostgreSQL 16 API for Point Register (pointregister.com), the fixed asset register. The
design follows the Bluekios API: the `exception`, `factory`, `utils`, `records` and `entities` packages were carried
over from it and adapted.

## Layout

- `config`, `exception`, `factory`, `utils`, `records`, `entities`: shared foundations.
- Business modules, each split into `api` (controllers, DTOs), `application` (services) and `domain` (entities):
  `identity`, `organisation`, `access`, `reference`, `catalogue` (sectors, templates, categories, fields), `location`,
  `asset` (the register, its event ledger, custody, condition and exits), `approval` (approval rules and steps of
  movements and exits), `movement` (movements and third parties), `stocktake`, plus `audit` and `notification`.
- Other modules change an asset only through `AssetLedger` (place, holder, status, condition and its event). A module
  that holds assets (open movement, pending exit, open stock-take) implements `AssetHold`.
- Modules call each other through application services only, never another module's entities directly for writes.

## Data access

Use the reusable classes in `com.pointregister.factory` by default:

- **`CrudService`**: save, find, get, delete and count on JPA entities.
- **`QueryBuilder<T>`**: fluent JPA queries, e.g. `Branch.query(em).where(...).andWhereIn(...).list()`.
- **`Pagination<T>`**: every paged list. It returns `PagedResult`, so don't hand-write `LIMIT`/`OFFSET` paging.

For raw SQL, use `cs.sql(sql)` / `QueryBuilder.nativeQuery(sql)` with `.param(...)`, then `.list()`, `.update()`,
`.scalar()` or `.count()`. Accepted uses: ltree operators (`<@`, `@>`, `subpath`), `ON CONFLICT` upserts (counters,
organisation codes), bulk updates of a subtree, and the append-only audit insert.

If one of these classes is missing something you need, improve the class. Don't work around it.

## Entities

- Every entity extends `BaseModel` (UUID v7 `id`, `@Version version`, `deleted_at`) through `Auditable`
  (`created_at/by`, `updated_at/by`; the "by" is the signed-in person's email).
- Tenant tables extend `OrganisationRecord` (`organisation_id` as Hibernate `@TenantId`).
- Each entity has `public static final String _field` names and a static `query(EntityManager)`.
- DTOs are separate classes; copy with `JavaUtils.copyNonNull(source, target, READ_ONLY...)`.

## Tenant isolation (do not weaken)

- PostgreSQL row-level security on every tenant table (V6). The API connects as `asset_app` (not the owner,
  no BYPASSRLS).
- `TenantTransactionManager` sets `app.current_org` / `app.current_user` on every transaction from the token.
  All reads are `@Transactional(readOnly = true)`; a query outside a transaction sees no tenant rows.
- Flows with no token (sign-up, sign-in, refresh) bind the organisation themselves with `TenantSession.bind`.
  `SystemContext.run` is for the rare signed-in flow that crosses organisations (switch organisation).
- Another organisation's id always answers 404, never 403.
- A SECURITY DEFINER lookup (a public token, a nightly job's organisations) runs as `asset_owner`, which is not
  BYPASSRLS, and FORCE RLS applies to it: each table it reads needs the owner's read-only `definer_lookup` policy
  (V69; add new tables in a new migration). Tests migrate as a non-superuser `asset_owner`, as production does.
- `RowLevelSecurityTest` and `ApiFlowTest` are release blockers.

## Sign-in (do not bypass)

- Every way of signing in (password, Google, Apple, link confirmation, accepting an invitation) ends in the private
  `AuthService.signIn(...)`. For a person with 2FA it returns a challenge instead of tokens; only
  `POST /auth/mfa/verify` completes the sign-in. Never call `TokenService.start` from anywhere else.
- Wrong passwords and wrong second-factor codes count towards the same lock (10 failures, 15 minutes); the count is
  cleared only when a sign-in completes.
- A Google or Apple identity is linked to an existing account only after the account is confirmed (password or
  emailed code), never on the email match alone.
- Methods that throw `ApiError` inside a `noRollbackFor = ApiError.class` transaction must carry the same rule,
  or the shared transaction is marked rollback-only and the client gets a 500.

## Audit and limits

- Data changes of organisation records are logged by `EntityAuditListener` (field diffs); mark secrets
  `@AuditIgnore`. Write explicit `audit.record(...)` only for what the listener cannot see (native bulk SQL, semantic
  events such as `OWNERSHIP_TRANSFERRED`) and security events (`AuditService.recordForUser`).
- Rate limits (`AuthLimits` / `RateLimiter`) run in the controller, before the service's transaction opens.
- `Idempotency-Key` is opt-in: add new create endpoints to `IdempotencyFilter.CREATE_ENDPOINTS`. Never list an
  endpoint whose response holds a secret (recovery codes, authenticator keys, tokens): responses are stored 24 hours.

## Files

- Uploads go through `storage.Uploads`: a pre-signed ticket writes only `org/<id>/<area>/incoming/...`; `confirm`
  checks the organisation's prefix, size and file signature, then copies the bytes to the final key the service
  stores. Never store or serve an `incoming/` key, and never accept a key from another organisation's prefix.

## API conventions

- Paths under `/api/v1`; responses are `ApiResponse<T>` (`success`, `message`, `statusCode`, `data`, `error`).
  `error` carries a stable code (`BRANCH_CYCLE`, `VERSION_CONFLICT`, ...); validation field errors go in `data`.
- Throw `ApiError(status, message, CODE)`; `RateLimited` for 429 with `Retry-After`.
- Writes send the `version` they read; a mismatch is 409 `VERSION_CONFLICT`.
- Permissions: `@PreAuthorize("@access.can('BRANCH_MANAGE', #id)")` checks the role. Branch reach is checked in
  the service (`AccessService.requireReachable` / `reachesAll`) and answers 404, so it never reveals what is out of reach.
- Sector reach works the same way: a member limited to some sectors (`membership_sector`) sees nothing of the others.
  Check it in the service with `AccessService.sectorScope()` / `requireSector` and answer 404.

## Database migrations

Flyway, `src/main/resources/db/migration`, forward only. Never edit an applied migration; add the next `V<n>__`.
New tenant tables need: `organisation_id`, the base columns, an entry in the RLS loop (or their own policy) and
the cross-tenant test list in `RowLevelSecurityTest`.

## Build

`./mvnw verify` (JDK 25; set `JAVA_HOME` to it). Tests start an embedded PostgreSQL 16, no Docker needed.
