# Phase 0 and 1: status against the technical spec

Checked against "Technical Spec — Phase 0 and 1: Foundations and Core Platform" (revision 25), section by section.
**Done** means built and covered by tests; **Partial** says what is missing; **Not started** is still to build.
Deviations made on purpose are listed at the end.

## Acceptance criteria

| # | Criterion | Status |
|---|---|---|
| 1 | Organisations A and B fully isolated; automated cross-tenant suite | **Done** in code: RLS at database level (`RowLevelSecurityTest`) and the generated API suite over every OpenAPI endpoint with an id (`CrossTenantApiTest`: A's token, B's ids, 404, B unchanged). No staging yet. |
| 2 | Sign up with email/password, Google or Apple → new organisation, default branch, Owner | **Done** (Google and Apple verified against a fake key server in tests). Real client ids: the registration steps are in the README (carry-over item 16); registering them in the Google and Apple consoles is left to the account owner. |
| 3 | Owner completes the wizard: phone, 2FA, 3-level tree, invite a user who accepts | **Done** (`PhoneBackupAndSetupTest`, `TwoFactorSignInTest`, `MembersAndInvitationsTest`); SMS goes through a logging sender until a gateway is chosen. |
| 4 | Owner requires 2FA for Admins; enrol-only token at next sign-in | **Done** (`TwoFactorPolicyTest`) |
| 5 | Branch-limited user sees only their subtree, lands in it; every member has a home branch | **Done** |
| 6 | Every create, update and delete in the audit log with actor, time, IP, changed values | **Done** for organisation data (Hibernate listener, `{ field: [old, new] }`, `@AuditIgnore` secrets), plus explicit security events (`AuditLogTest`). |
| 7 | Platform admin verifies an organisation but cannot open its data without a support grant | **Done** (`PlatformConsoleTest`) |
| 8 | CI builds, tests and deploys to staging on merge to main | **Partial**: workflow in `.github/workflows/api.yml` (restart, health check, automatic rollback to the previous JAR); the server set-up is scripted (`deploy/`, carry-over item 15), but no staging server, DNS or secrets exist yet. |

## By section

### Repositories, tooling, environments, CI and deployment
- Done: Maven wrapper, Java 25, Spring Boot 4, profiles `local` / `staging` / `prod`, secrets from environment variables only, systemd unit (`deploy/`), CI build + test + staging deploy job, database roles script (`scripts/db/create-roles.sql`).
- Done also: logging (`logback-spring.xml`): staging and production write to journald (stdout with a syslog priority prefix, so `journalctl -p warning` works) and to a rotated JSON file `/var/log/asset-api/asset-api.json` (logstash format; daily and at 100 MB, gzipped, kept 14 days / 2 GB in staging and 30 days / 5 GB in production; `LOG_PATH` to move it; the unit's `LogsDirectory=` creates the folder). Locally, coloured console lines.
- Done (carry-over item 15, scripted; no server exists yet, and none of it was run here): `deploy/README.md` is the runbook.
  - **Server:** `deploy/setup-server.sh` sets up Ubuntu 24.04. It installs Temurin JDK 25 from Adoptium's apt repository, Nginx, certbot (webroot mode, renewal timer and an Nginx reload hook), the PostgreSQL 16 client, rclone and age, plus PostgreSQL 16 on localhost for staging. ufw allows only 22, 80 and 443. journald keeps the journal across reboots (2 GB, 30 days). It creates the `assetapi` and `assetbackup` accounts and a sudoers rule that lets the CI user restart the API only.
  - **Nginx:** `app.<domain>` serves the Angular build and proxies `/api/v1` (the build's endpoint). `api.<domain>` proxies the API only. HTTP redirects to HTTPS, and unknown names are refused. TLS 1.2/1.3.
  - **Headers:** HSTS (2 years, subdomains, no preload), CSP (the API: `default-src 'none'`; the web app: its own scripts plus the Google and Apple sign-in libraries, no inline script), `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy` and `nosniff`. Spring's copies are hidden.
  - **Limits:** bodies of 2 MB (files go straight to R2 or S3). `/actuator` is closed except `health`. A per-address flood limit sits in front of the API's own limits, its rejections logged below the error log's level. API responses are not gzipped (BREACH). Access lines have no client address or query string, and carry the request id the API logs.
  - **Client addresses:** the API listens on 127.0.0.1 in staging and production and believes `X-Forwarded-For` from loopback only (`server.tomcat.remoteip.internal-proxies`; Tomcat's default trusted every private range). Nginx overwrites the header, so rate limits, sessions and the audit log see the real client (`ForwardedClientIpTest`).
  - **Unit:** hardened (`ProtectSystem=strict` and others). The profile comes from the env file (`SPRING_PROFILES_ACTIVE`, default `prod`). Files are in R2 or S3: staging and production refuse local storage, so `setup-server.sh` requires the storage origins for the CSP.
  - **Backups:** `asset-db-backup.timer` runs at 01:30 UTC. It does a `pg_dump` as `asset_readonly`, checks that it reads back, encrypts it with age (the private key is kept offline), copies it off-site with rclone and keeps 7 days on the server; `last-success` is there for monitoring. V20 grants `asset_readonly` SELECT on sequences, without which the dump stopped at `rate_limit_hit_id_seq` (`BackupRoleTest` reads every table and sequence the way pg_dump does, sees every tenant, and cannot write). The scripts are root's (`/usr/local/lib/asset-backup`). `asset-db-restore-test.sh` is the quarterly restore test on a scratch server (it creates the asset roles the policies name, and refuses a server with a live `asset` database); production also keeps the provider's point-in-time recovery.
  - **Web app:** the CSP allows no inline script, so the owner UI moved its theme script to `theme-init.js` and turned off `inlineCritical` (its commit 9f93edb). Files without a hash (`index.html`, `theme-init.js`, `config.json`) are revalidated on every load; each environment writes its own `config.json` into the release.
  - **Not done:** a real server, DNS, certificates, the off-site bucket and the first restore test; `nginx -t` has not been run on these files; the web repository's CI.
- Done (carry-over item 16, code and docs): the README's "Google and Apple sign-in" section gives the console steps per environment (Google web, Android and iOS clients; Apple App ID, Services ID with domains and return URLs, private relay email registration), which id goes in `GOOGLE_CLIENT_IDS` / `APPLE_CLIENT_IDS` and which in the web app's `config.json`, and how to check a new environment. `deploy/env.example` lists both variables. Staging and production refuse to start with an id of the wrong shape (a Google id not ending in `.apps.googleusercontent.com`; an Apple id that is not reverse-DNS, is a ten-character Team ID or key id, or is a Google id), with signing keys over plain http, or with `OAUTH_REQUIRE_NONCE=false`; a provider left blank logs a warning (`OAuthClientIdCheckTest`).
  - **Not yet:** the ids themselves (needs the Google Cloud project and the Apple Developer membership); Apple token revocation on account deletion, needed only once an iOS app ships.

### Backend structure and conventions
- Done: modules `identity`, `organisation`, `access`, `audit`, `notification`, `reference` with api / application / domain layers; UUID v7 ids; base columns; timestamptz in UTC; `/api/v1`; 404 for other organisations' ids; `version` → 409 `VERSION_CONFLICT`; springdoc OpenAPI.
- Done: every log line carries `requestId`, `orgId` and `userId` (MDC; the last two only from a verified access token, cleared when the request ends), one access line per request (method, path, status, ms; never the query string; logger `com.pointregister.http`); no secrets or personal data: recipient addresses masked (`LogMasks`), database constraint errors log the constraint name only, unreadable bodies and bad parameters log no values (`LoggingTest`). Codes are logged only with `notification.log-codes` (local).
- Done also: `Idempotency-Key` on the create endpoints (`POST /branches`, `/invitations`, `/organisation/verification`; opt-in so no secret-bearing response is ever stored; success and 400/404/422 responses kept 24 hours per organisation and person, never one that sets a cookie; a repeat replays the response with `Idempotency-Replayed: true`, a different request with the same key is 422, a repeat while the first runs is 409); the storage module (Bluekios `ObjectStorage`, `S3Storage` with SigV4 for Cloudflare R2 or S3, and a local disk store that signs its own upload and download links), with uploads under `org/<id>/<area>/incoming/` and checks on confirm (the organisation's prefix, presence, size, and the file signature) before the bytes are copied to a final key no upload link can write.
- Done (carry-over item 12): module boundary tests (`ModuleBoundaryTest`, ArchUnit, no Spring context). Their rules:
  - domain classes depend on neither the application nor the api layer;
  - nothing outside an api package uses a controller;
  - no controller touches `EntityManager` or `CrudService`;
  - the shared foundations (exception, factory, records, entities, utils) know no business module;
  - no module's domain depends on another module's domain;
  - no code outside a module calls a setter or constructor of, or writes a field of, that module's entities.

  Making the tests pass moved three writes into the owning module's services:
  - sign-up now creates the Head office through `BranchService` and the Owner through `MemberService`;
  - the remembered active branch goes through `AccessService`;
  - accepting an invitation marks the email verified through `AuthService`.

  Known gaps, which bytecode cannot see: writes by reflection (`copyNonNull`), `CrudService.save` of another module's entity, and native SQL. Cycles between whole modules are not checked, because identity and access call each other's services by design.
- Not started: MapStruct (see deviations).

### Database schema
- Done: every Phase 1 table and Flyway V1–V8 as listed, plus V9 (invitation scope). Composite foreign keys keep references inside one organisation.

### Tenant isolation
- Done: policies with `NULLIF`, FORCE RLS, `asset_app` append-only on `audit_log`, context from the token only, `set_config(..., true)` in `TenantTransactionManager.doBegin`, read-only transactions for reads, Hibernate tenant filter as second guard (rejects a different organisation id), sign-up binds the new organisation, platform role limited to organisation status and verification.
- Done also: support sessions (READ ONLY transactions from a grant, see below).
- Not started: `TenantContext.runAs` for background jobs (no jobs yet).

### Authentication
- Done: sign-up in one transaction with audit entry; password ≥ 10 characters and not common (carry-over item 14: about 118,000 breached passwords of 10+ characters, see below); Argon2id; verification code and link (24 h); signed in straight away; inviting blocked until the email is verified; RS256 access tokens (15 min, `sub`, `org`, `mbr`, `role`, `amr`, `auth_time`, `jti`, `kid`); refresh tokens (256-bit, SHA-256 stored, 30-day sliding, rotation, family revoked on reuse, HttpOnly Secure SameSite=Strict cookie on `/api/v1/auth`, `X-Requested-With` required); switch organisation; lockout after 10 failures for 15 minutes; email codes 3 per 15 minutes; sessions list and revoke (at `/auth/sessions`, see deviations).
- Done: Google and Apple sign-in and sign-up (ID tokens checked against the providers' JWKS for signature, issuer, audience, expiry and verified email; Apple private relay flagged; name taken on Apple's first sign-in); `LINK_REQUIRED` with confirmation by password or emailed code; `SIGNUP_DETAILS_REQUIRED`; two-step sign-in: every path (password, Google, Apple, link confirmation, accepting an invitation) returns `{ mfaRequired, challengeId, methods }` for a person with 2FA, and only `POST /auth/mfa/verify` with an authenticator or recovery code issues tokens (challenge: 5 minutes, 5 attempts, single use; `amr` gets `mfa`).
- Done (carry-over item 10): re-confirmation. Sensitive actions need a sign-in within 10 minutes, or else `POST /auth/reconfirm {password | code}`, where the code is an authenticator or recovery code.
  - **Result:** a new access token with a fresh sign-in time. The session's refresh token takes it too, so a refresh within the window keeps it.
  - **Needs the live session:** the refresh cookie, for the same person and organisation, not revoked or expired, followed to the family's newest token within the refresh grace window. Otherwise it answers `SESSION_ENDED`, so an access token alone cannot be extended and signing out still ends a session.
  - **Sign-in methods** come from the session, never from the access token. A password adds only `pwd`; a code adds `mfa`.
  - **Wrong answers** count towards the account lock (the count is cleared only by a completed sign-in). The endpoint is rate-limited, and each re-confirmation is audited (`REAUTHENTICATED`).
  - **Not yet:** SMS or email codes and a fresh Google or Apple ID token are not accepted. A Google- or Apple-only person without 2FA signs in again instead. Changing the sign-in email has no endpoint yet.
- Done also: password reset (`POST /auth/password/forgot`, `/auth/password/reset`: 6-digit code or link, 1 hour, 5 attempts per code, 3 codes per 15 minutes, the same answer for unknown emails; a reset revokes every refresh token and refuses access tokens issued before it, keeps the sign-in lock, and caps wrong codes at 20 a day per person); rate limits shared across instances (`rate_limit_hit`, one locked check per bucket, applied before the request's transaction): sign-in 5 per minute per IP and email and 30 per minute per IP, sign-up 3 per hour per IP, reset requests 10 per hour per IP; emails are sent off the request thread, so timing reveals nothing; the common-password check: 117,570 breached passwords of 10 to 128 characters (`security/breached-passwords.txt`, from the SecLists 1M list, MIT; case-insensitive, a sorted array of about 6 MB), a word rule over 179 common words padded with digits or symbols, doubled or in leetspeak, and 287 exact patterns such as digit runs and keyboard walks.
- Done also: a 20-second grace window for refresh retries (a just-rotated token presented again from the same browser gets an access token only and leaves the cookie alone, audited as `REFRESH_RETRY`; an older or foreign retry still revokes the family).
- Done (carry-over item 10): ID-token nonces.
  - **Issuing:** `POST /auth/oauth/nonce` (public, 20 a minute per IP) returns a nonce that lives 10 minutes and works once. It also sets an HttpOnly cookie (`asset_nb`) with a binding secret, so only the client that asked can use the nonce.
  - **Checking:** the Google or Apple ID token's `nonce` claim must be the nonce or its SHA-256 in hex (as Apple's native apps send it). The request sends the nonce with the token (`/auth/google`, `/auth/apple`, invitation acceptance).
  - **Using up:** the nonce is used up only when the token grants something (sign-in, link, sign-up, invitation), so a sign-up that first comes back for the organisation's details can send the same token again. Used and expired nonces are purged hourly.
  - **Required by default:** `OAUTH_REQUIRE_NONCE=false` turns it off until the web and mobile clients send nonces.

### Setup wizard, phone verification and 2FA
- Done: authenticator app (160-bit secret encrypted with AES-256-GCM, `otpauth://` URI and key, ±1 step, codes never replayed), 10 single-use recovery codes shown once and regenerable, removing a factor (recent sign-in and a current code; the last one turns 2FA off), `GET /me/mfa`.
- Done: organisation 2FA policy (`NONE`, `ADMINS` = Owner and Admin, `EVERYONE`) set by the Owner with a recent sign-in, audited, newly covered members emailed; the Owner must have 2FA before requiring it of themselves. A covered person without 2FA gets an enrol-only access token at sign-in (also on switching organisation; no refresh token) that reaches only `GET /me/mfa`, `/me/mfa/totp/setup` and `/me/mfa/totp/confirm`; confirming completes the sign-in with full tokens. Full sessions of newly covered people end at their next request or refresh (`MFA_ENROLMENT_REQUIRED`). Removing the last factor is refused while any organisation's policy requires it; a lost or new phone is handled by setting up a new authenticator and confirming it with a current or recovery code, which replaces the old one. Where a policy applies, the session itself must have passed 2FA (`mfa` in its sign-in methods): otherwise switching into the organisation asks for a code, and refresh or the next request sends the person to sign in again.
- Done also: logo upload (PNG or JPG, at most 2 MB, through a pre-signed link; the organisation carries a 5-minute `logoUrl`).
- Done (carry-over item 9):
  - **Phone verification:** `POST /me/phone` and `/me/phone/verify`. Numbers are E.164 through libphonenumber, with Ghana as the default region, and must be mobile numbers.
  - **Code rules:** 6-digit codes, valid 5 minutes, 5 attempts, a resend after 60 seconds and 3 sends every 15 minutes. These count per person, channel and purpose, on rows that deleting a factor does not remove. Only salted hashes are stored.
  - **Changing the number:** the account's number changes only once the new one is verified. It needs a recent sign-in, and a new number ends the SMS backup.
  - **SmsSender gateway:** `SmsSender` with `TextMessages`, which sends after commit. `sms.provider` is `log` (local and tests; the text is shown only with `notification.log-codes`), `http` (a generic JSON gateway, item 13), `smsonlinegh` (SMSOnlineGH as the bluekios API uses it: `SMS_KEY`, sender id `Bluekios`, the answer's `handshake.label` must be `HSHK_OK`; copied for testing, to be changed) or `none` (the default, which answers `SMS_UNAVAILABLE`). The `log` provider is refused in staging and production.
  - **SMS and email backup factors:** `POST /me/mfa/sms` and `/me/mfa/email`, each with `/confirm`. Both need a recent sign-in and a confirmed authenticator (`AUTHENTICATOR_REQUIRED`). SMS needs a verified phone; email needs a verified address.
  - **Backup codes at sign-in:** the challenge's `methods` list them, `POST /auth/mfa/send {challengeId, method}` sends a code for that challenge only, and `POST /auth/mfa/verify` accepts it. Removing the last authenticator removes the backups.
  - **Work email for Apple relay users:** `POST /me/work-email` and `/verify`, with a recent sign-in. The verified address becomes the contact email for notices and email codes; a new one ends the email backup. The profile shows `workEmail` and `workEmailNeeded`.
  - **Setup progress:** `GET /setup/progress` returns `{steps: [{key, scope, done, skipped, required, skippable}], percent, finished}`. Each person has `phone`, `two_factor` and, for relay users, `work_email`. Owners and Admins also have `organisation_details`, `branches` and `invite_users`. `PUT /setup/steps/{key} {state: SKIPPED|OPEN|DONE}` skips or resumes a step, and `DONE` confirms the branch review only. `two_factor` cannot be skipped when the organisation's policy covers the person.
- Decisions where the spec is silent:
  - the step keys above;
  - a step is done from the data itself (details: logo, registration number, TIN or digital address; branches: more than one, or the review confirmed; invitations: at least one sent);
  - `percent` counts done steps only;
  - work-email codes live 15 minutes, because email is slower than SMS;
  - wrong codes when confirming a new backup count only against that code, not the account lock, since that step already needs a recent sign-in;
  - the step-up checks for replacing or removing an authenticator accept an authenticator or recovery code, not SMS or email codes.
- Accepted limits:
  - one person may receive up to 3 SMS per purpose (phone, backup set-up, sign-in) in 15 minutes;
  - code hashes are SHA-256 with stored salts, like email tokens, so a reader of the database could brute-force a live 6-digit code within its 5 minutes; an HMAC with a server key is a later hardening;
  - the SMS gateway for production is still an open decision; SMSOnlineGH (from the bluekios API) is set up for testing.

### Organisations, branch hierarchy, roles and permissions
- Done: organisation codes (ORG- + 6 Crockford Base32, retried on collision), several organisations per person with the switcher, always one Owner, ownership transfer; branch labels from the counter, ltree paths with GiST index, subtree and ancestors, depth cap 5, move with cycle and depth checks in one statement, audit entry, close only without open sub-branches, closed branches read only, reopen, last open branch cannot close, Head office at sign-up, branch types; the permission matrix; Admin cannot grant Owner; branch scope all/selected, worked out once per request, `@access.can(...)`; home branch required and always reachable; landing branch and `homeBranch` / `activeBranch` / `accessibleBranches` on sign-in and `/me`; `PUT /me/active-branch`; members with a closed home branch flagged (`needsHomeBranch`); invitations with role, home branch and extra branches, 7-day hashed link, accept as new or existing user, revoke, resend, every step audited.
- Done: accepting an invitation with Google or Apple (the ID token's email must be the invited one). An actor limited to some branches sees and manages only members and invitations limited to branches they reach. An invitation stops working when its sender may no longer grant what it gives.
- Done (carry-over item 11): members whose home branch was moved out of their scope are flagged.
  - **What counts as out of scope:** access always includes the home branch, so this means a branch move took a SELECTED member's home branch out from under all of their extra branches; their access quietly followed it elsewhere in the tree.
  - **Flagging:** the move flags them in the same transaction (`membership.home_review`), audits each one (`HOME_BRANCH_OUT_OF_SCOPE`) and counts them on `BRANCH_MOVED`.
  - **On the members screen:** `needsHomeBranch` with `homeBranchIssue` `CLOSED` or `MOVED_OUT_OF_SCOPE`, and `GET /members?needsHomeBranch=true`.
  - **Clearing:** the flag clears when another Admin sets the member's home branch or branch access, on re-joining by invitation, or on becoming Owner. It is ignored for members with access to all branches.
  - **Accepted:** the count and per-member entries name members outside a branch-limited mover's reach.
  - Concurrent tree changes are serialised per organisation.

### Audit log, platform admin and support access
- Done: append-only table and writer; entries for the actions above and `REFRESH_TOKEN_REUSED`.
- Done also: the Hibernate listener records every insert, update and delete of organisation data in the same transaction (`BRANCH_CREATE`, `MEMBERSHIP_UPDATE`, ...; `@AuditIgnore` values appear as `"changed"`); security events `SIGN_IN`, `SIGN_IN_FAILED`, `ACCOUNT_LOCKED`, `PASSWORD_RESET`, `MFA_ENROLLED`, `MFA_REPLACED`, `MFA_REMOVED`, `RECOVERY_CODE_USED`, `REFRESH_TOKEN_REUSED`, `SECURITY_POLICY_CHANGED`, `OWNERSHIP_TRANSFERRED` (events about a person go to every organisation they belong to); `GET /audit-log` (date, user, action, entity type and id filters) and `GET /audit-log/export` (CSV, at most 50,000 rows, formula-safe cells).
- Done also: the platform console on its own connection as `asset_platform` (V7, V14), which cannot read tenant tables (tested): separate accounts, sign-in at `/platform/auth/*` with a mandatory authenticator (enrolled at the first sign-in), lock after 10 failures, optional IP allow-list (`PLATFORM_ALLOWED_IPS`), the first admin created from `PLATFORM_BOOTSTRAP_EMAIL`/`PASSWORD`; organisation list with member counts (kept on the organisation by a trigger, so the platform never reads memberships), verification documents with 5-minute links, approve or reject with a note, suspend (with a reason) or reactivate, and the platform's own audit log (`platform_audit_log`).
- Done also: support grants (`GET, POST /support-grants`, `DELETE /support-grants/{id}`, `GET /support-grants/active` for the banner): 1 to 72 hours, a reason, `READ` or `WRITE`, optionally one named platform admin, a recent sign-in to create; `POST /platform/support-sessions` gives a support token (at most 15 minutes, never past the grant) that works as the app with the organisation bound and a support role (read: view and member lists; write: also organisation, branch and member management; never security, ownership, support grants, invitations or anything about a person); read grants run in `READ ONLY` transactions (the database refuses writes, `SUPPORT_READ_ONLY`); every request is written to the organisation's audit log as the platform admin; a revoked or expired grant ends the session at once (`SUPPORT_ENDED`).
- Support limits (review): even a write grant never changes roles or member status, removes members, or submits verification (`NOT_IN_SUPPORT_SESSION`); the session also ends when the organisation is suspended or the platform admin is disabled; route blocks match the decoded path (no `%6De` way round); idempotency keys are skipped for support; audit entries carry the query string; console views of an organisation, its documents and its grants are in the platform log, as are failed sign-ins for unknown emails; a locked platform account answers like a wrong password; a pending authenticator secret is shown again, not replaced; the member count trigger is incremental; the organisation-switcher policies apply to `asset_app` only and the platform role has no membership rights.
- Accepted limits: anyone who knows a platform admin's email can lock the account for 15 minutes (inherent to any lock; the IP allow-list is the mitigation); a support request refused before the audit filter (bad or expired token) is not written to the organisation's log, only the refusal status is returned.

### API endpoints

| Endpoint | Status |
|---|---|
| `POST /auth/signup`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/switch-organisation`, `/auth/email/verify`, `/auth/email/resend` | Done (login without MFA challenge) |
| `POST /auth/mfa/verify`, `/auth/google`, `/auth/apple`, `/auth/link/confirm` | Done |
| `POST /auth/password/forgot`, `/auth/password/reset` | Done |
| `GET, PATCH /me`, `GET /me/organisations`, `PUT /me/active-branch` | Done |
| `GET, DELETE /me/sessions[/{id}]` | Done, at `/auth/sessions` |
| `POST /me/mfa/totp/setup`, `/me/mfa/totp/confirm`, `/me/mfa/recovery-codes`, `DELETE /me/mfa/{factorId}` | Done (plus `GET /me/mfa`) |
| `POST /me/mfa/sms`, `/me/mfa/email`, `/me/phone*`, `GET /setup/progress` | Done (plus `/confirm` for each factor, `POST /auth/mfa/send`, `POST /me/work-email*`, `PUT /setup/steps/{key}`) |
| `GET, PATCH /organisation`, `POST /organisation/transfer-ownership` | Done |
| `PUT /organisation/security-policy` | Done |
| `POST /organisation/logo-upload`, `POST /organisation/verification` | Done (plus `PUT`/`DELETE /organisation/logo`, `POST /organisation/verification/upload`, `GET /organisation/verification`) |
| `GET /branches?view=tree|flat`, `POST /branches`, `GET, PATCH /branches/{id}`, `/move`, `/close`, `/reopen` | Done (plus `/branches/{id}/ancestors`) |
| `GET /members`, `PATCH, DELETE /members/{id}` | Done (plus `GET /members/{id}`) |
| `GET, POST /invitations`, `DELETE /invitations/{id}`, `POST /invitations/{id}/resend`, `POST /invitations/accept` | Done |
| `GET /invitations/accept?token=` | Done as `POST /invitations/preview` (see deviations) |
| `GET /roles`, `GET /reference/regions` | Done |
| `GET /audit-log` | Done (plus `GET /audit-log/export` for CSV) |
| `GET, POST /support-grants`, `DELETE /support-grants/{id}` | Done (plus `GET /support-grants/active`) |
| `POST /platform/auth/login`, `/platform/auth/mfa/verify`, `GET /platform/organisations`, `POST /platform/organisations/{id}/verify|reject|suspend|reactivate`, `POST /platform/support-sessions` | Done (plus `GET /platform/organisations/{id}`, `.../verification-documents`, `.../support-grants`, `GET /platform/audit-log`) |

### Angular web app
Separate repository `fixedregister-owner-ui` (the tenant app; the platform admin area is not part of it).
- Done: standalone components and signals; the spec's routes (`/signup`, `/login`, `/login/mfa`, `/verify-email`,
  `/invite/:token`, `/settings/organisation|security|branches|members|roles`, `/account/security`); runtime
  `config.json` (API URL, Google and Apple client ids); access token in memory, refresh cookie, one shared refresh on
  a 401 with the waiting requests retried; auth, error and request-id interceptors; auth, guest, enrol-only and
  permission guards; shell with organisation switcher, active-branch switcher, user menu and email-verification
  banner; sign-up, sign-in, Google and Apple (Identity Services / Sign in with Apple JS, link-account and sign-up
  details steps), 2FA challenge and enrol-only set-up; 2FA set-up with QR code and key, recovery codes shown once
  with copy and download; branch tree (create, edit, move, close, reopen, details page with breadcrumbs, paged list);
  members (role, home branch, scope, suspend, remove, transfer ownership) and invitations (invite, resend, revoke,
  accept); read-only roles matrix; organisation details and 2FA policy; sessions and organisations on the account page.
- Partial: the branch tree moves through a "Move" panel, not drag and drop; the dashboard checklist stands in for the
  setup wizard until `GET /setup/progress` exists.
- Next (API ready since 27fadb6): forgot and reset password (`/forgot`, `/reset`), audit log viewer with CSV export
  (`/settings/audit-log`).
- Not started (waiting on the API): phone verification (+233 input), logo upload and verification documents, support
  access, setup progress, idempotency keys, the Phase 2 sector switcher.
- Not started: unit tests and Playwright end-to-end tests; the generated OpenAPI client (hand-written clients in
  `core/api` follow the API records); CI for the web repository.
- Deviations: Bootstrap 5 + ng-bootstrap with the Bluekios Fluent 2 theme instead of Angular Material (the owner's
  choice); `qrcode` instead of `angularx-qrcode`; notices use ngx-sonner.

### Testing and security checklist
- Done: unit tests for ltree maths and scope; integration tests on a real PostgreSQL 16 (embedded, started by the tests) connected as `asset_app`; database-level cross-tenant suite; refresh rotation and reuse; cookie flags; CORS limited to the app origin; `asset_app` not owner and no BYPASSRLS; `audit_log` not updatable; secrets never in Git.
- Done also: Google and Apple tokens tested against a fake key server (signature, audience, issuer, expiry, unverified email); the generated cross-tenant API suite; a test that every route not on the public list answers 401 without a token or with a bad one (`SecurityRoutesTest`).
- Done (carry-over item 17, `SecurityRoutesTest`): every mapped route not on the public list answers 401 without a token, and 401 `TOKEN_INVALID` with a garbage, expired, other-key, unknown-key-id, other-issuer, unsigned (`alg: none`), HS256-with-our-public-key or platform token (control tokens with the same claims, signed as the API signs, get past the token check, so each refusal is for the one thing changed). The public list may hold only the entries in `SecurityRoutesTest.APPROVED_PUBLIC` (no regex or per-method entries), each must match a real route, and every method and route it opens must be in `APPROVED_PUBLIC_ROUTES` (so a new `DELETE` under a public wildcard, or a new `/platform/auth/` step, fails until approved). Every `/platform/**` route outside `/platform/auth/` answers 401 `PLATFORM_UNAUTHENTICATED` without a token, with garbage and with an organisation token. Paths dressed as public routes (`/platform/../me`, encoded dots and slashes, `;` segments, `//me`) answer 400 or 401; the actuator exposes `health` and `info`, and only `health` answers without a token. Not changed: `PlatformGuard` still decides `/platform/auth/` on the raw URI (it fails closed: an encoded `/platform/%61uth/login` is asked for a platform token). The JWT filter now matches the public list against the decoded path within the application, the same one the support and enrol-only checks use, instead of the raw request URI.
- Done (carry-over item 13): WireMock fakes for the outside services, with their failure cases:
  - **Google and Apple:** the fake key server (`FakeIdentityProvider`) is a WireMock server. Expired tokens, wrong audiences and issuers stay in `GoogleAppleSignInTest`. When a provider's keys cannot be fetched, sign-in now answers 503 `PROVIDER_UNAVAILABLE` instead of 401 `ID_TOKEN_INVALID` (`ExternalServicesTest`). A token whose key id is not in the cached keys stays 401, including when the refresh is rate-limited (`GoogleAppleSignInTest`). Cached keys keep working through an outage until their 5-minute cache runs out. Key fetches wait up to 2 s to connect and 3 s to read (nimbus's default of 500 ms turned slow fetches into outages).
  - **Gateway URLs:** `sms.http.url` must be http(s) with a host (https in staging and production); the email endpoints must be https, or plain http to localhost only.
  - **SMS:** a new `sms.provider=http` (`HttpSmsSender`: a JSON POST of `to`, `from` and `text` with a bearer key; https only in staging and production) runs against a WireMock gateway. The code that reaches the gateway verifies the phone; when the gateway is down the request still answers 200, the failure is logged without the text, and asking again after the minute's wait works.
  - **Email:** the Resend and Postmark endpoints are configurable (`pointregister.mail.resend.endpoint`, `.postmark.endpoint`). The sign-up email goes through a WireMock Resend and its code verifies the address; a provider outage does not fail sign-up. `MailApiTest` covers ids, 429 and 5xx (retryable), other 4xx and Postmark's error codes (not retryable), and an unreachable provider.
- Done (carry-over item 13): Dependabot (`.github/dependabot.yml`: Maven and GitHub Actions, weekly, Spring Boot grouped, major Spring Boot upgrades left out) and OWASP dependency-check (`./mvnw -Powasp verify`; the `Security` workflow runs it weekly, on demand, and on pushes to main and pull requests that change `pom.xml`, and fails on CVSS 7 or more; accepted findings go in `dependency-check-suppressions.xml` with a reason). It needs an `NVD_API_KEY` secret, both as an Actions secret and as a Dependabot secret (Dependabot's pull requests see only the latter), to download the vulnerability data in reasonable time; it was not run on this machine.
- Not started: Playwright. Infrastructure (TLS, headers via Nginx, backups): scripted under carry-over item 15, not yet run on a server.

## Deviations made on purpose

- **Errors and paging follow the Bluekios API** (as asked): the `ApiResponse` envelope with the stable code in `error`, and `PagedResult` (`pageResult`, `page`, `pageSize`, `count`, `totalPages`) instead of RFC 9457 problem+json and `{items, page, size, totalItems}`.
- **DTO mapping** uses the Bluekios `JavaUtils.copyNonNull` pattern instead of MapStruct.
- **Access tokens** use jjwt (as Bluekios does) instead of nimbus-jose-jwt; same RS256 and `kid`.
- **Sessions endpoints are at `/auth/sessions`**: the refresh cookie is scoped to `/api/v1/auth`, and the current session can only be recognised where the cookie is sent.
- **Invitation preview is `POST /invitations/preview`** with the token in the body, not `GET ...?token=`: query strings end up in access logs and Referer headers.
- **TOTP** uses the RFC 6238 code carried over from Bluekios instead of the dev.samstevens.totp library.
- **Logo and documents** are named `org/<id>/branding/<uuid>.<ext>` and `org/<id>/verification/<uuid>.<ext>` rather than `logo.<ext>`, so a new logo never overwrites the old one before it is confirmed; both live in the private bucket and are read through 5-minute signed links.
- **Invitation links carry the organisation id** (`<orgId>.<secret>`), so accepting before sign-in works under row-level security without any bypass.
- **Common passwords**: a word rule plus a pattern list rather than a downloaded breach corpus (no network access while building); adding a public top-100k list is a one-file change to `security/common-passwords.txt`.
- **Rate limits** use a shared database table (as Bluekios does) instead of bucket4j, so every API instance sees the same counts.
- **Tests use an embedded PostgreSQL 16** (zonky, as Bluekios does) instead of an installed one or a CI service.
