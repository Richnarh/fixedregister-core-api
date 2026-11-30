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
