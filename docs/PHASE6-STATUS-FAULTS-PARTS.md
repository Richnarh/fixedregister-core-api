# Phase 6: faults, the public QR page, parts and work-order costs (status)

This is my share of Phase 6. The foundation, plans, meter readings, the scheduler and the work-order lifecycle are the core session's (V49).

Still to come from me:
- service contracts (the `ContractCover` the core asks for)
- operating hours and uptime
- the asset's Maintenance tab and the dashboards
- reports
- the contract-expiry and part alerts' job
- the sync actions

## Endpoints

| Method | Path | Permission | What |
|---|---|---|---|
| GET | /fault-requests | MAINTENANCE_VIEW | The inbox. Filters: status, branchId (subtree), sector, assetId, channel. |
| POST | /fault-requests | FAULT_REPORT | Report from the app: description, usable, priority, the reporter's uploaded files. |
| GET | /fault-requests/{id} | MAINTENANCE_VIEW | One report, with its files' media ids. |
| POST | /fault-requests/{id}/convert | WORK_ORDER_CREATE | Make a work order of it. Corrective by default; out of service when reported unusable. |
| POST | /fault-requests/{id}/merge | WORK_ORDER_CREATE | Join an open work order on the same asset. |
| POST | /fault-requests/{id}/dismiss | WORK_ORDER_CREATE | Dismiss, with a reason. |
| GET | /assets/{id}/public-token | MAINTENANCE_VIEW | Whether a live QR link exists, and whether public reporting is on. |
| POST | /assets/{id}/public-token | MAINTENANCE_SETTINGS | Make or rotate the link. The token and `<web>/f/<token>` are in this answer only. |
| DELETE | /assets/{id}/public-token | MAINTENANCE_SETTINGS | Revoke the link. |
| GET | /public/faults/{token} | none | Asset name and branch name only. |
| POST | /public/faults/{token}/photos | none | Upload ticket for one photo. |
| POST | /public/faults/{token} | none | The report; answers its reference. |
| GET, POST | /stores | MAINTENANCE_VIEW / PARTS_MANAGE | Stores in reach; a new store. |
| PATCH | /stores/{id} | PARTS_MANAGE | Rename, change location, close or reopen. |
| GET, POST | /parts | MAINTENANCE_VIEW / PARTS_MANAGE | The catalogue, with on-hand quantity and value in the stores in reach; filter belowMinimum. |
| GET, PATCH | /parts/{id} | MAINTENANCE_VIEW / PARTS_MANAGE | One part; change it. |
| GET, PATCH | /parts/{id}/stock | MAINTENANCE_VIEW / PARTS_MANAGE | Stock per store with reorder suggestions; a store's minimum and reorder levels. |
| POST | /part-movements | PARTS_MANAGE | RECEIVE, ADJUST (signed, with a reason) or TRANSFER between stores. |
| GET | /part-movements | MAINTENANCE_VIEW | History. Filters: part, store, work order. |
| GET | /work-orders/{id}/costs | MAINTENANCE_VIEW | Labour, parts, vendor and other costs, totals, estimate and approval, parts out. |
| POST | /work-orders/{id}/labour | WORK_ORDER_EXECUTE | Hours × rate (the member's by default), or a flat amount. |
| DELETE | /work-orders/{id}/labour/{lineId} | WORK_ORDER_EXECUTE | Remove a labour line. |
| POST | /work-orders/{id}/costs | WORK_ORDER_EXECUTE | A VENDOR charge (with its invoice reference) or an OTHER cost. |
| DELETE | /work-orders/{id}/costs/{lineId} | WORK_ORDER_EXECUTE | Remove a vendor or other cost. Parts are returned instead. |
| POST | /work-orders/{id}/parts | WORK_ORDER_EXECUTE | ISSUE from a store (average cost now) or RETURN (at the issue cost, up to what is out). |
| GET, PUT | /maintenance/labour-rates/{membershipId} | MAINTENANCE_VIEW / MAINTENANCE_SETTINGS | A member's hourly rate (`membership.labour_rate`). |

## How it works

### Faults

- **Reporting:** writes FAULT_REPORTED on the asset. "Not usable" starts downtime (the core's `startDowntime`); the asset row is locked first, so two reports at once give one downtime.
- **Convert:** uses the core's `createFromFault`. Out of service, the work order takes over the downtime; still in use, the fault's downtime ends.
- **Merge:** records FAULT_MERGED on the work order.
- **Dismiss:** ends the fault's downtime, unless another new fault on the asset still says it cannot be used; then the downtime moves to that fault.

### The public QR page

- The token is random, 32 characters. Only its SHA-256 is stored.
- `asset_public_token_find` (V50) gives only the organisation and asset of a live token. Everything else is read with that organisation bound.
- Unknown token, revoked token, reporting switched off, asset gone: all answer the same 404.
- Rate limits (configurable, `maintenance.public-faults.*`):
  - Page views: 60 a minute per address.
  - Reports: 10 an hour per address, 5 a day per asset (the token's hash is the bucket).
  - Photo tickets: 30 an hour per address, 15 a day per asset.
- Photos are checked by size and file signature, and moved to final keys before the report's transaction. A failed report deletes them.
- The reporter's address is kept only as a salted hash (`maintenance.public-faults.ip-salt`).

### Stock

- `PartStockLedger` is the only writer. Each change is an append-only `part_movement` row plus the store's `part_stock` row, locked with FOR UPDATE.
- Stock never goes below zero (409 `STOCK_INSUFFICIENT`).
- The moving average per store is in `StockRules`.
- Transfers lock both stores in id order, so two transfers in opposite directions cannot deadlock.
- A store crossing below its minimum emails its branch's PARTS_MANAGE holders.

### Costs

- Every change locks the work order at the version read (`lockForCosts`), then calls `costsChanged(total)`. An extra above the tolerance is re-approved by the core.

### Notifications (email)

| Event | Who is told |
|---|---|
| New fault | The branch's asset managers (WORK_ORDER_ASSIGN, the asset's sector) |
| Assigned | The assignee |
| A plan's work (FROM_PLAN) | The assignee, else the asset managers |
| Approval needed (submitted, a level given, an extra cost) | WORK_ORDER_APPROVE at the branch |
| Completed | The creator and every member who reported its faults. Public reporters who left a phone get a text with their reference, when an SMS gateway is configured. |
| Service-level alerts (`MaintenanceAlertJob`, every 15 minutes) | The assignee and the asset managers |
| Part below minimum | The branch's PARTS_MANAGE holders |

- Service-level alerts cover a response or completion target in its last quarter (SOON) or missed (BREACHED), and preventive work past its due date. Each is sent once per target (`work_order.sla_alerts`, V50); a new target re-arms it.

## Known limits

- **Uploads:** no virus scanning yet; photos are checked by size and file signature only. Upload tickets that are never used leave objects under `incoming/`. A bucket lifecycle rule (expire `org/*/media/incoming/` after a day) should be set in R2/S3.
- **Fault references:** the public reference is sequential (FR-2026-00042), as the other numbers are.
- **Transfers between stores** are immediate (sent and received at once). There is no "in transit" for parts.
- **Labour rate:** written with native SQL on `membership.labour_rate` (a member setting the core added in V49).
- **Tests:** the cross-tenant suite still needs ids for the new `{id}` paths. No integration tests were written here, as instructed.
