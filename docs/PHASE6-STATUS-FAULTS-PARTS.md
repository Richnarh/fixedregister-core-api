# Phase 6: faults, the public QR page, parts and work-order costs (status)

This is my share of Phase 6. The foundation, plans, meter readings, the scheduler and the work-order lifecycle are the core session's (V49).

This covers all of my share: faults and the public page, stores, parts and costs, contracts, operating hours and uptime, the asset's Maintenance tab, the dashboards, the reports, the notifications and the sync actions.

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
| GET | /store-counts | MAINTENANCE_VIEW | Store counts (parts mode of the stock-take screen), newest first. Filters: storeId, status, branchId (subtree). |
| GET | /store-counts/{id} | MAINTENANCE_VIEW | A count with each part's on hand, counted, difference, its value at the average cost, and its resolution. |
| POST | /store-counts | PARTS_MANAGE | A draft count {storeId, name?, note?} (Idempotency-Key). |
| POST | /store-counts/{id}/start | PARTS_MANAGE | {version}: COUNTING, a line for each part the store holds. One count under way per store (409 `COUNT_OPEN`). |
| POST | /store-counts/{id}/counts | PARTS_MANAGE | {lines: [{partId, counted}]}: scanned or typed, again as often as needed; a part not on the list can be counted too. |
| POST | /store-counts/{id}/finish | PARTS_MANAGE | {version}: RECONCILING (409 `NOTHING_COUNTED`). |
| POST | /store-counts/{id}/close | PARTS_MANAGE | {version, note?, ignore?: [{partId, note}], costs?: [{partId, unitCost}]}: each difference posted as an ADJUST movement, or left with a note. More found of a part the store holds at no cost needs its unit cost (400 `COST_REQUIRED`, data.partId); a shortfall the store no longer holds: 409 `STOCK_INSUFFICIENT` with data.partId. |
| POST | /store-counts/{id}/cancel | PARTS_MANAGE | {note?}: nothing posted. |
| GET | /work-orders/{id}/costs | MAINTENANCE_VIEW | Labour, parts, vendor and other costs, totals, estimate and approval, parts out. |
| POST | /work-orders/{id}/labour | WORK_ORDER_EXECUTE | Hours × rate (the member's by default), or a flat amount. |
| DELETE | /work-orders/{id}/labour/{lineId} | WORK_ORDER_EXECUTE | Remove a labour line. |
| POST | /work-orders/{id}/costs | WORK_ORDER_EXECUTE | A VENDOR charge (with its invoice reference) or an OTHER cost. |
| DELETE | /work-orders/{id}/costs/{lineId} | WORK_ORDER_EXECUTE | Remove a vendor or other cost. Parts are returned instead. |
| POST | /work-orders/{id}/parts | WORK_ORDER_EXECUTE | ISSUE from a store (average cost now) or RETURN (at the issue cost, up to what is out). |
| GET, PUT | /maintenance/labour-rates/{membershipId} | MAINTENANCE_VIEW / MAINTENANCE_SETTINGS | A member's hourly rate (`membership.labour_rate`). |
| GET, POST | /service-contracts | MAINTENANCE_VIEW / VENDOR_CONTRACT_MANAGE | Contracts by end date. Filters: vendorId, active, expiringWithin, assetId (covering it today). |
| GET, PATCH | /service-contracts/{id} | MAINTENANCE_VIEW / VENDOR_CONTRACT_MANAGE | One contract with its performance. A new end date re-arms its reminders. |
| GET, POST | /service-contracts/{id}/documents | MAINTENANCE_VIEW / VENDOR_CONTRACT_MANAGE | Its documents, attached as evidence. |
| GET | /maintenance/operating-hours | MAINTENANCE_VIEW | Categories with their own weekly schedule. |
| PUT | /maintenance/operating-hours/{categoryId} | MAINTENANCE_SETTINGS | `{weeklySchedule}`: `{}` is 24/7, null takes the parent's. |
| GET | /assets/{id}/maintenance | MAINTENANCE_VIEW | Plans and next due, open work, history, downtime, lifetime and 12-month cost, uptime (30 days, 12 months), repair-or-replace. |
| GET | /maintenance/summary | MAINTENANCE_VIEW | `?level=organisation\|branch&branchId=&sector=`: dashboard figures. The organisation level adds branches rolled up, vendors' service levels, and the 12-month cost trend. |
| GET | /reports/maintenance/{type} | MAINTENANCE_VIEW | PDF or Excel: overdue, work-orders, costs, repair-replace, downtime, vendors, stock, part-movements, below-minimum, calibration (`?format=&from=&to=&branchId=&sector=&disposition=inline`). |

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

### Contracts

- `ServiceContractService` implements the core's `ContractCover`. A contract covers the assets it names, and the assets of its categories and the categories below them. With branches named, only those branches and the ones below them.
- When several contracts cover an asset, the one naming the asset wins, then the nearest category, then the latest start. Its targets come before the organisation's.
- Expiry reminders go 60, 30 and 7 days before the end date (V51 `expiry_reminded_days`, checked every 6 hours) to VENDOR_CONTRACT_MANAGE holders.

### Uptime and the dashboards

- Operating hours are set per category; a category without them takes its nearest parent's, else 24/7.
- Uptime counts downtime only inside those hours (`UptimeRules`).
- The dashboard follows reach and both switchers. A Technician's covers only their own work.
- Repair-or-replace: the 12-month cost is above the setting's % of the asset's cost (its book value until Phase 7).

### Sync actions (`/sync/push`)

- FAULT_REPORT, METER_READING (source MOBILE), WORK_ORDER_START, WORK_ORDER_TASKS, WORK_ORDER_COMPLETE and PART_ISSUE.
- They use the same services as the web. Work-order steps are taken at the current version.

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

- **Store counts (parts mode, V56):** each counted line keeps what the store held at the moment it was counted, so
  issues, receipts and transfers during the count are never counted twice; closing posts counted − held as an ADJUST
  movement (more found at the store's average cost). Parts not counted are left alone; a shortfall the store no
  longer holds is refused (409 `STOCK_INSUFFICIENT`). Counting from the mobile app (sync) is not built yet.
- **Costs after completion:** they skip re-approval. The work-order core's `costsChanged` acts only while the work is in progress or on hold; the core session is deciding the fix.

- **Uploads:** no virus scanning yet; photos are checked by size and file signature only. Upload tickets that are never used leave objects under `incoming/`. A bucket lifecycle rule (expire `org/*/media/incoming/` after a day) should be set in R2/S3.
- **Fault references:** the public reference is sequential (FR-2026-00042), as the other numbers are.
- **Transfers between stores** are immediate (sent and received at once). There is no "in transit" for parts.
- **Labour rate:** written with native SQL on `membership.labour_rate` (a member setting the core added in V49).
- **Tests:** the cross-tenant suite still needs ids for the new `{id}` paths. No integration tests were written here, as instructed.
