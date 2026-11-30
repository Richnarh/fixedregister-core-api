# Demo data

Every local start of the API makes sure the database has a complete, realistic organisation for trying Point
Register by hand: **Ridgeview Group (Demo)**, as the Bluekios API does with its demo shops. It is built on the first
start and left alone afterwards. It is built at start-up through the API's own services, so codes, the asset ledger,
holds, approvals and evidence are exactly what the app writes when people use it. Nothing here depends on the
machine it was made on: it needs only the repository, JDK 25 and PostgreSQL 16.

- **When:** on every start with the `local` profile (the default when no profile is set), and with the `demo`
  profile. Never with `staging` or `prod`, and not in the tests.
- **Where:** your usual local database (`asset`): the demo is an organisation of its own and changes nothing else
  there. A database of its own (`asset_demo`, step 3) is easier to throw away and rebuild.
- **Off:** set `DEMO_DATA=false` for a start without it (data already built stays).

## On a fresh machine

1. **Install** JDK 25 and PostgreSQL 16 (with `psql`), and clone the repository.
2. **Create the roles and the main database** once, as the PostgreSQL superuser:

   ```powershell
   psql -U postgres -f scripts/db/create-roles.sql
   ```

   It creates `asset_owner` (runs the migrations), `asset_app` (the API; no BYPASSRLS), `asset_platform` and
   `asset_readonly`, with the local passwords `asset_owner_local`, `asset_app_local`, `asset_platform_local` and
   `asset_readonly_local` (the defaults of the `local` profile), and the database `asset`.
3. **Optional: a separate demo database.** Skip this step to put the demo into `asset`. Otherwise:

   ```powershell
   psql -U postgres -f scripts/db/create-demo-database.sql
   ```

4. **Start the API** (Flyway creates the tables on the first start, then the demo is built; it takes a minute or
   two):

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-25.0.5.8-hotspot"   # wherever JDK 25 is
   $env:DB_NAME = "asset_demo"   # leave this out to use your usual "asset" database
   .\mvnw spring-boot:run
   ```

   On Linux or macOS: `./mvnw spring-boot:run` (add `DB_NAME=asset_demo` for the separate database).

   The log ends with `Demo data ready in N s: Ridgeview Group (Demo) (… assets)`. The API is then on
   http://localhost:8080/api/v1 (Swagger UI: http://localhost:8080/api/v1/swagger-ui.html).

### The settings

The `local` profile has a default for everything, so on a standard set-up nothing is needed (only `DB_NAME` for a
separate demo database). Set the others when your machine differs:

| Variable | Default (local profile) | What |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `local` | the profile; `local` builds the demo |
| `DEMO_DATA` | `true` | `false`: no demo on this start |
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `asset` | the database: `asset_demo` for the demo |
| `DB_USERNAME` | `asset_app` | the API's role |
| `DB_PASSWORD` | `asset_app_local` | its password |
| `DB_MIGRATION_USERNAME` | `asset_owner` | the role Flyway migrates as (same host, port and database) |
| `DB_MIGRATION_PASSWORD` | `asset_owner_local` | its password |
| `PLATFORM_DB_USERNAME` / `PLATFORM_DB_PASSWORD` | `asset_platform` / `asset_platform_local` | the platform console's connection (same URL) |
| `PORT` | `8080` | the API's port |
| `CLIENT_URL`, `APP_WEB_URL` | `http://localhost:4200` | the web app's address (CORS, links in emails) |
| `STORAGE_PROVIDER` | `local` | uploaded files on local disk (`storage.local.dir`) |
| `MAIL_HOST`, `MAIL_PORT` | `localhost`, `1025` | Mailpit, optional: codes are also logged with the local profile |

### The web app

Point the web app at this API: its `public/config.json` holds the API's URL (see the web app's README), e.g.
`http://localhost:8080/api/v1`, and the API's `CLIENT_URL` must be the web app's address.

## Who is who

Every demo member signs in with the password **`Ridgeview-Demo-2026`** (set in `DemoSeeder.PASSWORD`; demo data only).
Their emails are verified and none has two-factor sign-in, so they sign in at once.

| Email | Name | Role | Reach |
|---|---|---|---|
| `owner@ridgeview.test` | Ama Owusu | Owner | everything |
| `admin@ridgeview.test` | Kwame Asante | Admin | every branch and sector |
| `manager@ridgeview.test` | Efua Mensah | Asset manager | every branch and sector |
| `finance@ridgeview.test` | Yaw Boateng | Finance | every branch and sector |
| `auditor@ridgeview.test` | Akosua Darko | Auditor | every branch and sector |
| `kumasi.officer@ridgeview.test` | Kofi Adjei | Field officer | Kumasi Campus and Kumasi Annex only |
| `tema.storekeeper@ridgeview.test` | Kojo Frimpong | Field officer | Tema Depot only |
| `teacher@ridgeview.test` | Abena Owusu-Ansah | Viewer | Kumasi branches, Education sector only |

## What is in it

- **Sectors:** Education and General Business, with their template categories and fields; useful lives set on the
  categories used.
- **Branches:** Head office (Accra) with Tema Depot, Kumasi Campus (and Kumasi Annex below it) and Takoradi Office;
  each with a site, buildings and rooms that have codes (e.g. `HQ-102` ICT Room, `KSI-L1` Chemistry Lab).
- **Assets:** about 60, of both sectors, in every branch, with generated codes, costs, suppliers, invoice numbers,
  acquisition and in-service dates of different ages (so every age band shows), conditions, and a photo on most;
  a few have no photo, so **Missing evidence** lists them.
- **Rules:** exits of GHS 5,000 or more need Finance; transfers between branches of GHS 20,000 or more need an Admin;
  every damage report needs a photo, every new asset a photo.
- **Custody:** laptops assigned (two acknowledged, one not), check-outs due in 2 and 30 days, one returned assignment.
- **Moves and condition:** moves within the head office and Kumasi; an air conditioner under repair; a worn shelf.
- **Damage:** an open report (microscope), a resolved one (bunk bed), a major one with the pickup under repair.
- **Third parties:** a generator repairer, the Ghana Standards Authority (calibration), an equipment lessor.
- **Movements:** a completed transfer (head office to Tema), one in transit (Kumasi to the Annex), the generator with
  the repairer, and a high-value pickup transfer waiting for an Admin's approval (requested by the asset manager).
- **Exits:** a scrapped chair (completed), a lab computer sale waiting for Finance, a laptop donation approved by
  Finance, a printer written off as lost.
- **Stock-takes:** Takoradi closed and reconciled (a laptop found in the wrong room, relocated; one not found,
  ignored with a reason), the Annex being counted now (its assets held; one unknown code scanned), and a Tema draft.
- **Reports:** the dashboard, inventory and the reports have all of the above to show. Everything is dated the day
  the demo is built, so the asset flow report from yesterday to today shows 61 additions, the three exits (donated,
  scrapped, lost) and a closing of 58, balanced.

## Starting again

- Every later start finds `owner@ridgeview.test` and leaves the demo as it is (the log says so), so the data is
  never doubled, and what you changed in it while trying the app stays.
- To rebuild it from scratch in a separate `asset_demo`: stop the API, then

  ```powershell
  psql -U postgres -c "DROP DATABASE asset_demo WITH (FORCE)"
  ```

  ```powershell
  psql -U postgres -f scripts/db/create-demo-database.sql
  ```

  and start the API again. In your usual `asset` database the demo cannot be removed on its
  own (the asset ledger and audit log are append-only), so to rebuild it there, recreate that database, or use
  `asset_demo` instead.
- If a start stops part way (the log says `Demo data failed`, with the reason), rebuild it the same way: a half-made
  demo is not completed on the next start.
- Uploaded demo photos stay in the local storage folder after the database is dropped; delete them by hand if you
  care (`storage.local.dir`).
