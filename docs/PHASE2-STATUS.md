# Phase 2: status against the technical spec

Spec: "Technical Spec — Phase 2: Sector Framework and Asset Register" (an outline; the decisions below fill it in).
The Phase 0–1 carry-over items are tracked in [PHASE1-STATUS.md](PHASE1-STATUS.md).

**Done** means built and covered by tests; **Partial** says what is missing; **Not started** is still to build.

## Sectors and templates

- Done: the global catalogue (V18): `sector`, versioned `sector_template` (one current per sector),
  `template_category` (a tree by code) and `template_field`. Read only for `asset_app`.
- Done: seeds (V19), template version 1 of **Education** (19 categories, 23 fields) and **General Business**
  (13 categories, 18 fields). The trial is 30 days. `monthly_price` is NULL until the business sets the prices, and
  the sign-up screen shows no price while it is NULL.
- Done: `GET /sectors` (public, for the sign-up screen) and `GET /sectors/{code}`, which give the template's category
  tree and fields.
- Done: `GET /organisation/sectors` (ORG_VIEW) and `POST /organisation/sectors` `{"sectorCodes": [...]}`
  (SECTOR_MANAGE, opted into `Idempotency-Key`).
  - Enabling a sector copies its current template into the organisation's own `asset_category` tree
    (ltree labels `c1`, `c2`, ... from `org_counter`, depth at most 4), `field_definition` and `category_field`.
  - The sector starts as TRIAL, with `trial_ends_at` set.
  - Errors: 400 `SECTOR_UNKNOWN`; 409 `SECTOR_ALREADY_ENABLED`, also when two requests race. A failed request
    enables nothing.
  - The copy is native SQL, so one `SECTOR_ENABLED` audit event records the counts.
- Done: `GET /categories?sector=` (the trees, hidden ones flagged) and `GET /fields?sector=&categoryId=` (ASSET_VIEW).
  With a category, the answer holds the sector-wide fields, the category's own and those of the categories above it.
  Another organisation's category answers 404 `CATEGORY_NOT_FOUND`.
- Done: a required, non-skippable `sectors` step in `GET /setup/progress`, shown to whoever has SECTOR_MANAGE. The
  onboarding sector step is this step: sign-up itself takes no sectors.
- Done: the Phase 2 permissions and who holds them:

  | Permission | Roles |
  |---|---|
  | `SECTOR_MANAGE` | Owner, Admin |
  | `CATEGORY_MANAGE`, `ASSET_IMPORT` | Owner, Admin, Asset Manager |
  | `ASSET_CREATE`, `ASSET_EDIT`, `LABEL_PRINT` | Owner, Admin, Asset Manager, Field Officer |
  | `ASSET_VIEW` | every role |

  Support sessions (read and read-write) get `ASSET_VIEW` too, so support can see what the organisation
  registers. Nothing more of Phase 2 for now.

- Done: the four new tenant tables are in the V18 RLS loop and in `RowLevelSecurityTest`. `/sectors/{code}` is
  global and is left out of `CrossTenantApiTest`; `SectorCatalogueTest` covers the organisation's own data.
- Not started: plans and billing (`plan` is `STANDARD` for now); trial expiry; disabling a sector; moving an
  organisation to a newer template version; the sector switcher and the All sectors view; sector-limited roles.

## Categories and fields

- Done: `FieldRules`, the rules of the eight field types in one place (unit tested in `FieldRulesTest`, the spec's
  "JSONB validation for every field type"):
  - which settings each type takes: `maxLength` and `pattern` for text; `min` and `max` for numbers and dates;
    options for SELECT and MULTI_SELECT;
  - which values an asset's `attributes` may hold: unknown keys and empty required fields are errors, and text is
    trimmed and SELECT values stored as the option is spelt.
  The category and field endpoints and the asset register will use it.
- Done: `POST /categories` and `PATCH /categories/{id}` (CATEGORY_MANAGE):
  - adds a category under a parent of the same sector, or at the top, at most 4 levels deep;
  - the code is given or made from the name (`Smart boards` becomes `SMART_BOARDS`, then `SMART_BOARDS_2`);
  - a PATCH renames, hides or reorders and sends the `version` it read;
  - the code never changes; categories are not moved or deleted yet.
- Done: `POST /fields` and `PATCH /fields/{id}` (CATEGORY_MANAGE):
  - custom fields with a key given or made from the label;
  - a PATCH changes the label, required flag, options, unit, settings (checked by `FieldRules`), help text, order,
    hidden flag and the categories the field belongs to (an empty list means the whole sector);
  - the key and type never change, so stored attributes stay readable.
- Errors: 400 `SECTOR_NOT_ENABLED`, `CATEGORY_TOO_DEEP`, `CODE_INVALID`, `KEY_INVALID`, `FIELD_SETTINGS_INVALID`,
  `VERSION_REQUIRED`; 404 `CATEGORY_NOT_FOUND`, `FIELD_NOT_FOUND`; 409 `CATEGORY_CODE_TAKEN`, `FIELD_KEY_TAKEN`
  (also when two requests race), `VERSION_CONFLICT`.
- Done: both create endpoints opted into `Idempotency-Key`. `CrossTenantApiTest` covers both PATCH endpoints with
  organisation B's ids. Saves go through JPA, so the audit log has the field diffs.
- For the asset register to decide: a hidden field is left out of the form and not required; whether options in use
  can be removed; whether moving or deleting a category is needed.

## Locations

- Done: `location` (V21), a tree per branch of four types, SITE > BUILDING > FLOOR > ROOM. A child is always of a
  later type than its parent, and levels may be skipped (a site may hold rooms), so a tree is at most four deep.
  - `path` is an ltree of location labels (`l1.l7`, from `org_counter`) within the branch, so moving a branch
    leaves its locations alone. A location never changes branch.
  - Fields: name, optional code (unique in the organisation, any case), Ghana Post GPS digital address (stored as
    `GA-183-8164`; `ga 183 8164` and `GA1838164` are accepted), GPS (both or neither, in range), notes.
  - `UNIQUE (organisation_id, id)` is there for the asset register's foreign key. The table is under RLS and in
    `RowLevelSecurityTest`.
- Done: the endpoints.

  | Endpoint | Permission | What it does |
  |---|---|---|
  | `GET /locations?view=tree&branchId=` | BRANCH_VIEW | One branch's tree; `includeClosed` |
  | `GET /locations` | BRANCH_VIEW | Paged over reachable branches; `branchId`, `type`, `status`, `q` (name or code), `sort` |
  | `GET /locations/{id}`, `/{id}/ancestors` | BRANCH_VIEW | One location; its breadcrumbs from the top of the branch |
  | `POST /locations` | LOCATION_MANAGE | `branchId`, or `parentId` (its branch is taken); opted into `Idempotency-Key` |
  | `PATCH /locations/{id}` | LOCATION_MANAGE | Name, code, type, digital address, GPS (`clearGps`), notes; sends `version` |
  | `POST /locations/{id}/move` | LOCATION_MANAGE | `{newParentId, version}`, within the branch; the subtree moves in one statement, audited as `LOCATION_MOVED` |
  | `POST /locations/{id}/close`, `/reopen` | LOCATION_MANAGE | Close one that holds no open locations; reopen when its parent is open |

  - Reach: a location is found only when its branch is reachable; anything else answers 404 `LOCATION_NOT_FOUND`.
  - The locations of a closed branch are read only (409 `BRANCH_CLOSED`).
  - Errors: 400 `BRANCH_REQUIRED`, `NAME_REQUIRED`, `TYPE_REQUIRED`, `LOCATION_TYPE_ORDER`, `LOCATION_BRANCH_MISMATCH`,
    `LOCATION_CYCLE`, `DIGITAL_ADDRESS_INVALID`, `GPS_INVALID`; 409 `LOCATION_CODE_TAKEN`, `LOCATION_CLOSED`,
    `LOCATION_HAS_OPEN_CHILDREN`, `PARENT_CLOSED`, `VERSION_CONFLICT`.
  - Changes to one branch's tree are serialised by a transaction-scoped advisory lock on the branch (not a row
    lock, so they never deadlock with branch changes or block inserts that reference the branch).
- Done: `LOCATION_MANAGE` for Owner, Admin and Asset Manager. Support sessions get nothing new.
- Done: for the asset register, `LocationService.requireReachable(id)` gives a `LocationRef` (id, branch, path,
  type, open) or 404, and `requireUnderBranch(locationId, branchId)` adds 400 `LOCATION_BRANCH_MISMATCH`.
- Tests: unit tests only (`LocationRulesTest`, `LocationServiceTest`, `ModuleBoundaryTest`). Integration tests are
  not written or run, by instruction; `CrossTenantApiTest` and `RowLevelSecurityTest` got their location entries
  but were not run.
- Not yet: closing a location that still holds assets (the asset register adds that check); a map view.

## Not started

The asset register (JSONB validated against the field definitions), asset codes, the event ledger, media
and evidence, labels and scan, import, search and saved views.
