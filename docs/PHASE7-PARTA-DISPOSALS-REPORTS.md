# Phase 7 Part A: disposals, finance reports, dashboard and schedule (status)

This is my share of Part A. The books, the depreciation engine and runs, value adjustments, GRA pools and journals
are the core session's (V52); so is the opening-balance import (V55). No migration of mine: disposals use the V52
tables and the `disposal_number` counter.

## Disposal workflow

| Step | Status | What happens |
|---|---|---|
| Request | DRAFT | One asset or a lot (up to 500), from the asset or from a work order that found it beyond repair. It has a reason, a method (sale, auction, scrap, donation, trade-in, write-off, destroyed), estimated proceeds, extra steps asked for, and evidence files. A draft can be changed freely. |
| Submit | PENDING_APPROVAL | Needs at least one evidence file. The assets are locked; none may be held by a custodian or by a movement, stock-take or exit. The approval levels open (subject DISPOSAL, kind = method, value = the lot's net book value). The sector's extra steps are added: board of survey (PUBLIC_SECTOR), trustees (RELIGIOUS), donor (NGO), plus any asked for. From now on the disposal holds its assets. |
| Approve | APPROVED | Every level is approved, and every extra step is confirmed with its reference (the board's minute, the trustees' resolution, the donor's letter). Moves are no longer blocked, so a "Leaving for disposal" movement can take the assets out. |
| Execute | EXECUTED | Takes the date (not in the future), the actual proceeds, costs and buyer/recipient (required for a sale, auction, trade-in or donation), plus evidence. Proceeds are shared by net book value, rounded down to the cent with the leftover cents going to the largest remainders, or set by hand. Costs follow the proceeds. Each asset goes through `FinanceLedger.dispose`: depreciation to the date, gain or loss, the tax pool, journals. It then becomes DISPOSED and leaves the register. The requester and those who carry out disposals are told. |
| Reject / Cancel | REJECTED / CANCELLED | Rejection needs a note. Cancelling is for the requester or an approver. Neither is allowed while a dispatched removal movement is under way (409 `REMOVAL_IN_PROGRESS`). |

- Phase 3 exits and Phase 4 transfers record an executed disposal automatically, one per exit or transfer, through
  `AssetLeaving`. The method follows the exit type, or TRANSFER at the item's price share. Note: an exit dated in a
  month already depreciated by a posted run is now refused with 409 `DISPOSAL_BEFORE_POSTED`; the UI should explain
  that the exit date must be on or after the last posted month.
- Who sees a disposal: only people who reach every asset of the lot, by branch and by sector. The same rule applies to
  its evidence files (which also need FINANCE_VIEW or DISPOSAL_REQUEST), its notices and the approvals inbox.
- Approvals now announce each pending step (APPROVAL_NEEDED) to those who can decide it.

### Endpoints

| Method | Path | Permission | What |
|---|---|---|---|
| GET | /disposals | FINANCE_VIEW or DISPOSAL_REQUEST | Newest first. Filters: status, method, branchId (subtree), sector. |
| GET | /disposals/{id} | same | The assets (NBV, proceeds share, gain or loss, tax proceeds), extra steps, approval. |
| POST | /disposals | DISPOSAL_REQUEST | {assetIds, method, reason, estimatedProceeds?, currency?, sourceType? (ASSET, WORK_ORDER), sourceId?, extraSteps?, mediaIds?}. Idempotency-Key. |
| PATCH | /disposals/{id} | DISPOSAL_REQUEST | Change a draft {version, ...}. |
| POST | /disposals/{id}/submit | DISPOSAL_REQUEST | {version}. |
| POST | /disposals/{id}/approve | DISPOSAL_APPROVE | {note?} for the current level, or {extraStep, reference, note?}. |
| POST | /disposals/{id}/reject | DISPOSAL_APPROVE | {note}. |
| POST | /disposals/{id}/execute | DISPOSAL_EXECUTE | {version, disposalDate, actualProceeds, costs?, buyer?, allocation? (BY_NBV, MANUAL), shares?: [{assetId, proceeds}], movementId?, mediaIds}. |
| POST | /disposals/{id}/cancel | DISPOSAL_REQUEST or DISPOSAL_APPROVE | {note?}. |
| GET | /disposals/{id}/certificate | FINANCE_VIEW or DISPOSAL_REQUEST | PDF, once executed (409 `DISPOSAL_NOT_EXECUTED`). |

Evidence is uploaded with the media ticket flow, target `disposal`.

## Finance dashboard and the asset's schedule

- `GET /finance/dashboard?branchId=&sector=` (FINANCE_VIEW) returns:
  - per book: assets, cost, accumulated depreciation (with impairment) and net book value;
  - this month's run and the last posted run;
  - disposals pending approval and approved;
  - the non-capitalised count, and assets missing finance data (no book, or an incomplete one);
  - depreciation posted this financial year.
- `GET /assets/{id}/books/schedule` (FINANCE_VIEW): the accounting book's charge month by month and by year, to the
  end of the asset's life, from the last month charged, by method and convention.
  - A note explains when there is no projection: not capitalised, disposed of, incomplete, not depreciated, units of
    production, or fully depreciated.

## Finance reports

`GET /reports/finance/{type}?format=pdf|xlsx&bookId=&from=&to=&branchId=&sector=&disposition=inline` (FINANCE_VIEW).
The period defaults to the financial year so far.

| Type | What |
|---|---|
| schedule | The fixed asset schedule: opening NBV + additions − depreciation + revaluation − impairment − disposals = closing, by category and by branch. It has a Difference column (0 when the books tie), plus cost and accumulated depreciation by category. With the tax book's bookId it shows the pools. |
| depreciation | The posted charge per asset per run in the period. |
| forecast | Each straight-line or reducing-balance asset's charge per year to the end of its life, with a by-year total. |
| nbv-register | The accounting book as at `to`: cost, accumulated depreciation, NBV per asset. |
| additions-disposals | New assets and additions; executed disposals with proceeds, NBV and gain or loss. |
| capital-allowance | The GRA pools of the year of assessment (the year of `to`). |
| revaluations | Revaluations, impairments and reversals with NBV before and after. |
| non-capitalised | Assets below the capitalisation threshold. |
| reconciliation | The register's cost against the books. The period's depreciation, disposal gain or loss and additions against the journal lines they wrote. What the schedule leaves unexplained. Unexported journal lines. |

"As at" values are rolled back from today's book values: posted runs whose month ends after the date, depreciation
charged on later disposals, and value adjustments after the date (each keeps the values it found) are taken back.
Opening-balance imports dated inside the period appear in the schedule's Difference column, not as additions.
