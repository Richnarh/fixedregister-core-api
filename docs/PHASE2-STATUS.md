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

## Not started

Locations, the asset register (JSONB validated against the field definitions), asset codes, the event ledger, media
and evidence, labels and scan, import, search and saved views.
