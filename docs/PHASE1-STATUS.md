# Phase 0 and 1: status against the technical spec

Checked against "Technical Spec — Phase 0 and 1: Foundations and Core Platform" (revision 25), section by section.
**Done** means built and covered by tests; **Partial** says what is missing; **Not started** is still to build.
Deviations made on purpose are listed at the end.

## Acceptance criteria

| # | Criterion | Status |
|---|---|---|
| 1 | Organisations A and B fully isolated; automated cross-tenant suite | **Partial**: RLS at database level (`RowLevelSecurityTest`) and hand-written API checks (`ApiFlowTest`, `MembersAndInvitationsTest`). The generated suite that calls every OpenAPI endpoint with A's token and B's ids is not built. No staging yet. |
| 2 | Sign up with email/password, Google or Apple → new organisation, default branch, Owner | **Done** (Google and Apple verified against a fake key server in tests; real client ids still to be registered) |
| 3 | Owner completes the wizard: phone, 2FA, 3-level tree, invite a user who accepts | **Partial**: 2FA (authenticator app and recovery codes), tree and invite/accept done; phone verification and `GET /setup/progress` not started. |
| 4 | Owner requires 2FA for Admins; enrol-only token at next sign-in | **Done** (`TwoFactorPolicyTest`) |
| 5 | Branch-limited user sees only their subtree, lands in it; every member has a home branch | **Done** |
| 6 | Every create, update and delete in the audit log with actor, time, IP, changed values | **Partial**: explicit entries for organisation, branch, membership, invitation and sign-in actions; the Hibernate listener that records every change is not built. |
| 7 | Platform admin verifies an organisation but cannot open its data without a support grant | **Not started** (grants and policies for `asset_platform` exist in V7) |
| 8 | CI builds, tests and deploys to staging on merge to main | **Partial**: workflow in `.github/workflows/api.yml`; staging server, secrets and Nginx not set up. |

## By section

### Repositories, tooling, environments, CI and deployment
- Done: Maven wrapper, Java 25, Spring Boot 4, profiles `local` / `staging` / `prod`, secrets from environment variables only, systemd unit (`deploy/`), CI build + test + staging deploy job, database roles script (`scripts/db/create-roles.sql`).
- Not started: Nginx config, server set-up, JSON log file and journald set-up, backups, the web repository and its CI.

### Backend structure and conventions
- Done: modules `identity`, `organisation`, `access`, `audit`, `notification`, `reference` with api / application / domain layers; UUID v7 ids; base columns; timestamptz in UTC; `/api/v1`; 404 for other organisations' ids; `version` → 409 `VERSION_CONFLICT`; springdoc OpenAPI.
- Partial: logs carry `requestId` (MDC) but are not JSON yet and have no orgId/userId.
- Not started: Idempotency-Key handling (table exists), storage module, Spring Modulith / ArchUnit module tests, MapStruct (see deviations).

### Database schema
- Done: every Phase 1 table and Flyway V1–V8 as listed, plus V9 (invitation scope). Composite foreign keys keep references inside one organisation.

### Tenant isolation
- Done: policies with `NULLIF`, FORCE RLS, `asset_app` append-only on `audit_log`, context from the token only, `set_config(..., true)` in `TenantTransactionManager.doBegin`, read-only transactions for reads, Hibernate tenant filter as second guard (rejects a different organisation id), sign-up binds the new organisation, platform role limited to organisation status and verification.
- Not started: `TenantContext.runAs` for background jobs (no jobs yet), support sessions (READ ONLY transactions from a grant).

### Authentication
- Done: sign-up in one transaction with audit entry; password ≥ 10 characters and a common-password list (small list: extend before production); Argon2id; verification code and link (24 h); signed in straight away; inviting blocked until the email is verified; RS256 access tokens (15 min, `sub`, `org`, `mbr`, `role`, `amr`, `auth_time`, `jti`, `kid`); refresh tokens (256-bit, SHA-256 stored, 30-day sliding, rotation, family revoked on reuse, HttpOnly Secure SameSite=Strict cookie on `/api/v1/auth`, `X-Requested-With` required); switch organisation; lockout after 10 failures for 15 minutes; email codes 3 per 15 minutes; sessions list and revoke (at `/auth/sessions`, see deviations).
- Done: Google and Apple sign-in and sign-up (ID tokens checked against the providers' JWKS for signature, issuer, audience, expiry and verified email; Apple private relay flagged; name taken on Apple's first sign-in); `LINK_REQUIRED` with confirmation by password or emailed code; `SIGNUP_DETAILS_REQUIRED`; two-step sign-in: every path (password, Google, Apple, link confirmation, accepting an invitation) returns `{ mfaRequired, challengeId, methods }` for a person with 2FA, and only `POST /auth/mfa/verify` with an authenticator or recovery code issues tokens (challenge: 5 minutes, 5 attempts, single use; `amr` gets `mfa`).
- Partial: re-confirmation is "signed in within 10 minutes" (plus a current code for 2FA changes); no password re-entry path yet.
- Not started: password reset, per-IP rate limits (5/min sign-in, 3/h sign-up), a grace window for refresh retries, ID-token nonces.

### Setup wizard, phone verification and 2FA
- Done: authenticator app (160-bit secret encrypted with AES-256-GCM, `otpauth://` URI and key, ±1 step, codes never replayed), 10 single-use recovery codes shown once and regenerable, removing a factor (recent sign-in and a current code; the last one turns 2FA off), `GET /me/mfa`.
- Done: organisation 2FA policy (`NONE`, `ADMINS` = Owner and Admin, `EVERYONE`) set by the Owner with a recent sign-in, audited, newly covered members emailed; the Owner must have 2FA before requiring it of themselves. A covered person without 2FA gets an enrol-only access token at sign-in (also on switching organisation; no refresh token) that reaches only `GET /me/mfa`, `/me/mfa/totp/setup` and `/me/mfa/totp/confirm`; confirming completes the sign-in with full tokens. Full sessions of newly covered people end at their next request or refresh (`MFA_ENROLMENT_REQUIRED`). Removing the last factor is refused while any organisation's policy requires it; a lost or new phone is handled by setting up a new authenticator and confirming it with a current or recovery code, which replaces the old one. Where a policy applies, the session itself must have passed 2FA (`mfa` in its sign-in methods): otherwise switching into the organisation asks for a code, and refresh or the next request sends the person to sign in again.
- Not started: `GET /setup/progress`, phone verification and SMS sender, SMS and email backup factors, logo upload, work email for Apple relay users.

### Organisations, branch hierarchy, roles and permissions
- Done: organisation codes (ORG- + 6 Crockford Base32, retried on collision), several organisations per person with the switcher, always one Owner, ownership transfer; branch labels from the counter, ltree paths with GiST index, subtree and ancestors, depth cap 5, move with cycle and depth checks in one statement, audit entry, close only without open sub-branches, closed branches read only, reopen, last open branch cannot close, Head office at sign-up, branch types; the permission matrix; Admin cannot grant Owner; branch scope all/selected, worked out once per request, `@access.can(...)`; home branch required and always reachable; landing branch and `homeBranch` / `activeBranch` / `accessibleBranches` on sign-in and `/me`; `PUT /me/active-branch`; members with a closed home branch flagged (`needsHomeBranch`); invitations with role, home branch and extra branches, 7-day hashed link, accept as new or existing user, revoke, resend, every step audited.
- Done: accepting an invitation with Google or Apple (the ID token's email must be the invited one). An actor limited to some branches sees and manages only members and invitations limited to branches they reach. An invitation stops working when its sender may no longer grant what it gives.
- Partial: members whose home branch was moved out of their scope are not flagged yet. Concurrent tree changes are serialised per organisation.

### Audit log, platform admin and support access
- Done: append-only table and writer; entries for the actions above and `REFRESH_TOKEN_REUSED`.
- Not started: Hibernate listener with `@AuditIgnore`; sign-in failure, lock and 2FA events; `GET /audit-log` with filters and CSV; platform admin accounts, sign-in, organisation list, verification review, suspend/reactivate; support grants and sessions.

### API endpoints

| Endpoint | Status |
|---|---|
| `POST /auth/signup`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/switch-organisation`, `/auth/email/verify`, `/auth/email/resend` | Done (login without MFA challenge) |
| `POST /auth/mfa/verify`, `/auth/google`, `/auth/apple`, `/auth/link/confirm` | Done |
| `POST /auth/password/forgot`, `/auth/password/reset` | Not started |
| `GET, PATCH /me`, `GET /me/organisations`, `PUT /me/active-branch` | Done |
| `GET, DELETE /me/sessions[/{id}]` | Done, at `/auth/sessions` |
| `POST /me/mfa/totp/setup`, `/me/mfa/totp/confirm`, `/me/mfa/recovery-codes`, `DELETE /me/mfa/{factorId}` | Done (plus `GET /me/mfa`) |
| `POST /me/mfa/sms`, `/me/mfa/email`, `/me/phone*`, `GET /setup/progress` | Not started |
| `GET, PATCH /organisation`, `POST /organisation/transfer-ownership` | Done |
| `PUT /organisation/security-policy` | Done |
| `POST /organisation/logo-upload`, `POST /organisation/verification` | Not started |
| `GET /branches?view=tree|flat`, `POST /branches`, `GET, PATCH /branches/{id}`, `/move`, `/close`, `/reopen` | Done (plus `/branches/{id}/ancestors`) |
| `GET /members`, `PATCH, DELETE /members/{id}` | Done (plus `GET /members/{id}`) |
| `GET, POST /invitations`, `DELETE /invitations/{id}`, `POST /invitations/{id}/resend`, `POST /invitations/accept` | Done |
| `GET /invitations/accept?token=` | Done as `POST /invitations/preview` (see deviations) |
| `GET /roles`, `GET /reference/regions` | Done |
| `GET /audit-log`, `/support-grants*`, `/platform/*` | Not started |

### Angular web app
- Not started (separate `asset-web` repository).

### Testing and security checklist
- Done: unit tests for ltree maths and scope; integration tests on a real PostgreSQL 16 (embedded, started by the tests) connected as `asset_app`; database-level cross-tenant suite; refresh rotation and reuse; cookie flags; CORS limited to the app origin; `asset_app` not owner and no BYPASSRLS; `audit_log` not updatable; secrets never in Git.
- Done also: Google and Apple tokens tested against a local fake key server (signature, audience, issuer, expiry, unverified email).
- Not started: generated API cross-tenant suite, WireMock fakes for SMS and email, Playwright, Dependabot and OWASP dependency-check, infrastructure items (TLS, headers via Nginx, backups).

## Deviations made on purpose

- **Errors and paging follow the Bluekios API** (as asked): the `ApiResponse` envelope with the stable code in `error`, and `PagedResult` (`pageResult`, `page`, `pageSize`, `count`, `totalPages`) instead of RFC 9457 problem+json and `{items, page, size, totalItems}`.
- **DTO mapping** uses the Bluekios `JavaUtils.copyNonNull` pattern instead of MapStruct.
- **Access tokens** use jjwt (as Bluekios does) instead of nimbus-jose-jwt; same RS256 and `kid`.
- **Sessions endpoints are at `/auth/sessions`**: the refresh cookie is scoped to `/api/v1/auth`, and the current session can only be recognised where the cookie is sent.
- **Invitation preview is `POST /invitations/preview`** with the token in the body, not `GET ...?token=`: query strings end up in access logs and Referer headers.
- **TOTP** uses the RFC 6238 code carried over from Bluekios instead of the dev.samstevens.totp library.
- **Invitation links carry the organisation id** (`<orgId>.<secret>`), so accepting before sign-in works under row-level security without any bypass.
- **Tests use an embedded PostgreSQL 16** (zonky, as Bluekios does) instead of an installed one or a CI service.
