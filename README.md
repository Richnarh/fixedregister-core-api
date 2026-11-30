# Point Register API (asset-api)

The API of Point Register (pointregister.com), the fixed asset register: Spring Boot 4 on Java 25, PostgreSQL 16,
Flyway. Phase 0 and 1 (foundations and core platform) of the technical spec are in place; progress against the spec is
in [docs/PHASE1-STATUS.md](docs/PHASE1-STATUS.md).

## What is in place

- Conventions carried over from the Bluekios API: `ApiError` / `ApiExceptionHandler`, `ApiResponse`, `CrudService`,
  `QueryBuilder`, `Pagination` / `PagedResult`, `BaseModel` / `Auditable` entities.
- Tenant isolation: PostgreSQL row-level security on every tenant table, the tenant set on every transaction, and
  Hibernate's tenant filter as a second guard.
- Sign-up and sign-in with a password, Google or Apple; two-step sign-in (authenticator, recovery, SMS and email
  codes); lockout, rate limits, password reset, refresh-token rotation, sessions, organisation switch.
- Organisations, the branch tree, roles and branch scope, members and invitations, the setup wizard, phone
  verification, logo and verification uploads, the audit log, the platform console and support grants.

## Run locally

1. PostgreSQL 16 on localhost:5432. Create the database and roles once:
   `psql -U postgres -f scripts/db/create-roles.sql`
2. Optional: Mailpit on localhost:1025 to catch email (codes are also logged with the `local` profile).
3. `./mvnw spring-boot:run` (JDK 25). The API is on http://localhost:8080/api/v1, Swagger UI on
   http://localhost:8080/api/v1/swagger-ui.html.

Google and Apple sign-in stay off until their client ids are set (below); a local run works without them.

Demo data: the first local start builds a complete demo organisation, Ridgeview Group (Demo), with members,
branches, assets and every workflow (`DEMO_DATA=false` turns it off). Sign-ins and how to reset it: `docs/DEMO-DATA.md`.

## Test

`./mvnw verify`. The tests start an embedded PostgreSQL 16, run every migration and connect as `asset_app`, so
row-level security is always exercised. Google, Apple, SMS and email run against WireMock fakes.
`RowLevelSecurityTest` and `ApiFlowTest` are release blockers.

## Google and Apple sign-in

The web app gets an ID token from Google or Apple and posts it to `/auth/google` or `/auth/apple`. The API checks
the token's signature against the provider's published keys, its issuer, expiry, verified email, the nonce it
issued (`POST /auth/oauth/nonce`) and its **audience**, which must be one of the client ids below. There is no
client secret, Team ID or private key on the API: it never exchanges authorization codes.

Register one set per environment (local, staging, production), so a staging token is never accepted by
production. Each provider is off while its variable is blank. In staging and production the API refuses to start
when an id has the wrong shape (a client secret, a Team ID or a key id pasted by mistake), when the signing keys
would be fetched over plain http, or when nonces are turned off; it logs a warning when a provider is off.

| Where | API (`/etc/asset-api/env`) | Web app (`config.json` next to `index.html`) |
| --- | --- | --- |
| Google | `GOOGLE_CLIENT_IDS`: the web client id, then the Android and iOS ones when the apps exist, comma-separated | `googleClientId`: the web client id |
| Apple | `APPLE_CLIENT_IDS`: the Services ID, then the app's bundle id when the iOS app exists | `appleClientId`: the Services ID; `appleRedirectUri`: the return URL registered with it |

The web app's ids must also appear in the API's lists, or every sign-in answers `ID_TOKEN_INVALID`.

### Google

1. In the [Google Cloud console](https://console.cloud.google.com/), create a project per environment (or one
   project with a client per environment).
2. **Google Auth Platform → Branding**: app name, support email, logo, the app's home page, privacy policy and
   terms links, and the authorised domain (for example `pointregister.com`). The logo is optional: Google shows the
   name and logo on the consent screen only after a short brand verification. **Audience**: External. **Data
   Access**: nothing to add; `openid`, `email` and `profile` are granted by default and need no scope review.
   Publish the app (leave Testing) before pilots, or only listed test users can sign in.
3. **Clients → Create client → Web application**. Authorised JavaScript origins: the web app's origin, for
   example `https://app.pointregister.com` (staging: `https://staging.pointregister.com`; local: `http://localhost:4200` and
   `http://localhost`). Redirect URIs are not used: the web app uses Google Identity Services' One Tap prompt
   (FedCM), which checks only the origin.
4. Copy the client id (`<number>-<key>.apps.googleusercontent.com`) into `GOOGLE_CLIENT_IDS` and the web app's
   `googleClientId`. Ignore the client secret.
5. Later, for the mobile apps: an **Android** client (package name and the signing certificate's SHA-1) and an
   **iOS** client (bundle id); add both ids to `GOOGLE_CLIENT_IDS`. Android tokens requested with the web client
   id as the server client id carry the web id as their audience.

### Apple

Needs a paid Apple Developer Program membership (organisation account, so the consent screen shows the company).

1. [Certificates, Identifiers and Profiles](https://developer.apple.com/account/resources/identifiers/list) →
   **Identifiers → App IDs**: register a primary App ID (for example `com.pointregister`) with **Sign in with
   Apple** enabled. This is also the iOS app's bundle id later.
2. **Identifiers → Services IDs**: register one per environment (for example `com.pointregister.web`,
   `com.pointregister.web.staging`). Enable Sign in with Apple, **Configure**, choose the primary App ID, and add:
   - Domains: the web app's host, for example `app.pointregister.com` (no scheme). Apple does not accept `localhost`,
     so test Apple sign-in on staging or through an https tunnel.
   - Return URLs: the web app's sign-in page, for example `https://app.pointregister.com/login`. The web app uses
     Apple's pop-up, so Apple never opens it, but it must still match `appleRedirectUri` exactly.
3. Copy the Services ID (the identifier, not the Team ID or a key id) into `APPLE_CLIENT_IDS` and the web app's
   `appleClientId`.
4. **Email to private relay addresses**: people who hide their email get an `@privaterelay.appleid.com`
   address, and Apple drops mail to it unless the sender is registered. Under **Services → Sign in with Apple for
   Email Communication**, register the sending domain of `MAIL_FROM` (it must pass SPF; DKIM is recommended) or
   the exact address. With a mail provider, the bounce (return-path) domain must pass SPF too. Relay users are
   always asked for a work email as well (`workEmailNeeded`); until the domain is registered, nothing reaches
   their relay address.
5. Later, for the iOS app: add the bundle id to `APPLE_CLIENT_IDS`. App Store apps must let people delete their
   account, and one that offers Sign in with Apple must then revoke the person's Apple tokens; that needs the
   Team ID, a Sign in with Apple key and the authorization code flow, which the API does not do yet.

### Checking a new environment

1. Start the API and look for `Google sign-in is on (1 client id(s))` and `Apple sign-in is on ...` in the log.
2. In the web app, sign up with Google and with Apple (one with "Hide my email"), then sign out and sign in again.
3. A refused sign-in answers `ID_TOKEN_INVALID`: at debug level the log usually says why (audience, issuer, expiry).
   `PROVIDER_DISABLED` means the API's variable is blank; `PROVIDER_UNAVAILABLE` that the provider's keys could not
   be fetched (outbound https to `www.googleapis.com` and `appleid.apple.com` must be open).

## Deploy

A JAR under systemd behind Nginx on Ubuntu 24.04: `deploy/README.md` covers the server set-up (`deploy/setup-server.sh`:
Temurin 25, Nginx with TLS and security headers, ufw, journald), releases and rollback, logs, and the nightly
encrypted, off-site `pg_dump` with its quarterly restore test. CI deploys to staging from `.github/workflows/api.yml`.
