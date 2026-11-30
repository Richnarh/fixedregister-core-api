# Phase 3 status: custody, movements, stock-take and inventory

Spec: [Technical Spec — Phase 3](https://claude.ai/artifact/NAtR54mj8aEmEbpRTpXFrk). Phase 2 is in
[PHASE2-STATUS.md](PHASE2-STATUS.md).

**Done** means built and covered by unit tests (integration tests are neither written nor run, by instruction);
**Partial** says what is missing; **Not started** is still to build.

## Who builds what

| Area | Session |
|---|---|
| Foundation (below), custody, moves within a branch, condition and damage, exits and approvals, Phase 2 carry-overs, then stock-take | API session "Fixed register API implementation" |
| Movements (all types), third parties, gate pass and transfer note, movements summary, overdue alerts, receipt differences; re-claiming a BRANCH-scoped code on receipt | API session "Item 16 continuation" |
| Inventory and "as at", asset flow report, dashboard, reports and exports | whichever API session is free first |

## Foundation (V31)

- Done: two statuses for an asset that is away, `IN_TRANSIT` and `WITH_THIRD_PARTY`, set by movements only.
  - Allowed status moves are in `AssetRules.TRANSITIONS`; `DISPOSED` is final.
  - `DISPOSED` is set by the exit workflow only. The asset form may not set the three workflow statuses (400
    `STATUS_NOT_ALLOWED`), nor bring an asset that is away back (409 `ASSET_AWAY`). Any other move must be allowed
    (409 `STATUS_TRANSITION_NOT_ALLOWED`).
- Done: the ledger's event types are the `AssetEventType` enum; the database checks only their form, so a workflow
  adds its types without a migration.
- Done: `AssetLedger`, the one way other modules change an asset's place, holder, status or condition.
  - `apply(assetId, type, change, data)` locks the row, checks the transition, the branch, location and custodian,
    and appends the event (with `changes`) in the caller's transaction.
  - `record(...)` appends an event that changes nothing; `reachable(...)` and `find(...)` read an asset.
- Done: holds. A module that can hold assets (an open movement, a pending exit, an open stock-take) implements
  `AssetHold`; `AssetLedger.requireFree(ids, purpose, exceptKind, exceptRef)` answers 409 `ASSET_HELD` with the holds
  in `data`. The asset form's change of place or status is checked too.
- Done: approval rules and approvals (`approval` module).
  - A rule: subject (`MOVEMENT` or `EXIT`), kind (a movement or exit type, or any), minimum value, level 1 to 5, and an
    approver role (or any role with the subject's approve permission).
  - A request gets one step per level that applies. Of several rules on one level, the highest minimum decides,
    then a kind-specific rule. No rule applying means approved at once.
  - `ApprovalService.open / decide / cancel / state` for the workflows. Never your own request (409 `SELF_APPROVAL`);
    a step with a role is for that role or the Owner (403 `APPROVER_ROLE_REQUIRED`); a rejection needs a note and
    cancels the later steps.
  - `GET, POST /approval-rules`, `PATCH /approval-rules/{id}` (`APPROVAL_RULE_MANAGE`; reading also for approvers),
    `GET /approvals/waiting` (my inbox).
- Done: the Phase 3 permissions, seeded with their role grants: `CUSTODY_MANAGE`, `CONDITION_REPORT`,
  `MOVEMENT_VIEW`, `MOVEMENT_CREATE`, `MOVEMENT_APPROVE`, `MOVEMENT_DISPATCH`, `MOVEMENT_RECEIVE`,
  `THIRD_PARTY_MANAGE`, `STOCKTAKE_MANAGE`, `STOCKTAKE_COUNT`, `EXIT_REQUEST`, `EXIT_APPROVE`,
  `APPROVAL_RULE_MANAGE`, `INVENTORY_VIEW`, `REPORT_VIEW`.
- Tests: `AssetRulesTest`, `AssetLedgerTest`, `ApprovalRulesTest`, `ModuleBoundaryTest`. `RowLevelSecurityTest` lists
  `approval_rule` and `approval` (not run).

## Custody, moves within a branch, condition and damage (V32)

- Done: custody (`custody_assignment`, one table for both kinds; the spec names `custody_assignment` and `checkout`).
  - `POST /assets/{id}/assign` and `/checkout` (`CUSTODY_MANAGE`) take `{version, membershipId, dueAt (check-out
    only), condition?, note?, signatureMediaId?}`. The asset must be in use or in store (409 `ASSET_NOT_AVAILABLE`),
    free of holds (409 `ASSET_HELD`) and held by nobody (409 `ASSET_IN_CUSTODY`). It becomes in use with that
    custodian: ASSIGNED or CHECKED_OUT. A check-out is due in the future and within two years (400
    `DUE_DATE_REQUIRED`, `DUE_DATE_PAST`, `DUE_DATE_TOO_FAR`).
  - `POST /assets/{id}/return` and `/checkin` take `{version, condition?, status? (IN_USE, IN_STORE, UNDER_REPAIR),
    note?, signatureMediaId?}`: RETURNED or CHECKED_IN. Returning a check-out (or checking in an assignment) is 409
    `CUSTODY_KIND_MISMATCH`; nobody holding it is 409 `NOT_IN_CUSTODY`. A custodian set on the asset form, with no
    record, can be returned too.
  - The responses carry `{asset, custody}`.
  - The signed acknowledgement: the signature image captured at hand-over or return is attached, locked, to that
    event. The custodian also acknowledges from their own account: `POST /custody/{id}/acknowledge` (anyone else's
    record is 404 `CUSTODY_NOT_FOUND`).
  - `GET /assets/{id}/custody` (history), `GET /custody?membershipId=&kind=&overdue=true` (held now, soonest due
    first), `GET /custody/mine`.
  - The asset form can no longer change a holder that has a custody record (409 `ASSET_IN_CUSTODY`).
  - Every step locks the asset row and checks the version read (`AssetLedger.lock`).
- Done: `POST /assets/{id}/move` (`MOVEMENT_CREATE`), the single-scan move within a branch: `{version, locationId,
  note?}`. Only an asset on site moves (409 `ASSET_NOT_MOVABLE`); another branch's location is 400
  `LOCATION_BRANCH_MISMATCH` (that is a movement). MOVED.
- Done: condition.
  - `POST /assets/{id}/condition` (`CONDITION_REPORT`): `{version, condition?, status?, note?}`; allowed transitions
    only. CONDITION_CHANGED, or STATUS_CHANGED when only the status changes.
  - The age band: the asset's `inServiceDate` (else acquisition date) and useful life (`usefulLifeMonths` on the
    asset, else on its category; both editable). `ageBand` on the asset: NEW (under a quarter of the life), MID_LIFE,
    LATE_LIFE, BEYOND_LIFE, UNKNOWN.
- Done: damage reports (`damage_report`).
  - `POST /assets/{id}/damage-reports` (`CONDITION_REPORT`): `{version, occurredOn?, cause, severity, description,
    costEstimate?, currency?, responsibleMembershipId?, responsibleName?, insuranceReference?, condition?, status?,
    mediaIds, confirmDuplicate?}`.
  - Evidence is required (400 `EVIDENCE_REQUIRED`); the files are locked on the DAMAGE_REPORTED event.
  - The duplicate check: an open report of the same cause within 7 days is 409 `DAMAGE_REPORT_DUPLICATE` (its id in
    `data`) unless `confirmDuplicate`.
  - Without a condition sent, the severity sets one when worse than now (moderate: fair, major: poor, total loss:
    broken).
  - `POST /damage-reports/{id}/resolve` `{version, resolution (REPAIRED, CLAIMED, WRITTEN_OFF, NO_ACTION), note?,
    condition?, status?}`: DAMAGE_RESOLVED. `GET /assets/{id}/damage-reports`, `GET /damage-reports?status=&severity=`,
    `GET /damage-reports/{id}`.
- Done (Phase 2 carry-over): evidence rules may name the workflow events (assigned, returned, checked out and in,
  moved, condition and status changes, damage reported and resolved, found, movement dispatch and receipt, third
  party out and back, reported short, exit requested, disposed).
- Tests: `CustodyConditionRulesTest`, `EvidenceRulesTest`, `AssetRulesTest`. `RowLevelSecurityTest` lists
  `custody_assignment` and `damage_report`; `CrossTenantApiTest` has B's custody record, damage report and approval
  rule. Neither run.
- Not yet: overdue check-out reminders (the list shows them; alerts come with the movements' overdue alerts);
  `Idempotency-Key` on the damage report (its path has an id, which the filter's list cannot match).

## Exits (V33)

- Done: `asset_exit`, numbered `EX-2026-00001` per organisation. Types: SOLD, DONATED, SCRAPPED, DESTROYED, LOST,
  STOLEN, RETURNED_TO_LESSOR (the spec's "lost or stolen" is two types, so reports can tell them apart).
  - `POST /asset-exits` (`EXIT_REQUEST`): `{assetId, version, type, reason, exitDate?, proceeds?, currency?,
    counterparty?, reference?, mediaIds}`.
  - Evidence is required (400 `EVIDENCE_REQUIRED`); the files are locked on the EXIT_REQUESTED event.
  - The asset must not be disposed of (409 `ASSET_DISPOSED`) or away (409 `ASSET_AWAY`); a missing asset leaves only
    as lost or stolen (409 `EXIT_TYPE_NOT_ALLOWED`); nobody may hold it (409 `ASSET_IN_CUSTODY`); no movement,
    stock-take or other exit may hold it (409 `ASSET_HELD`).
  - Proceeds only for a sale or scrapping (400 `PROCEEDS_NOT_ALLOWED`); the date at most 30 days ahead.
  - Approval: subject EXIT, kind the exit type, value the asset's cost (its book value until Phase 7). No rule
    applying, or the last step approved, completes it: the asset is DISPOSED (final), DISPOSED in the ledger, and its
    code RETIRED in the registry (`AssetLedger` retires the code of any asset it disposes of).
  - `POST /asset-exits/{id}/approve` (`EXIT_APPROVE`) `{approve, note}`; a rejection needs a note: EXIT_REJECTED.
    `POST /asset-exits/{id}/cancel` (the requester, or an approver): EXIT_CANCELLED. A closed exit is 409 `EXIT_CLOSED`.
  - `GET /asset-exits?status=&type=`, `GET /asset-exits/{id}` (with the approval steps).
  - A pending exit holds its asset against every other step.
- Done: archiving. `GET /assets` leaves disposed assets out unless `status=DISPOSED` is asked for.
- Tests: `ExitRulesTest`, `AssetLedgerTest`. `RowLevelSecurityTest` lists `asset_exit`; `CrossTenantApiTest` has B's
  pending exit. Neither run.
- Not yet: the search endpoint (`/assets/search`) still lists disposed assets with the rest; a single-owner
  organisation with an exit rule cannot approve its own request (409 `SELF_APPROVAL`), so it cancels or removes the rule.
