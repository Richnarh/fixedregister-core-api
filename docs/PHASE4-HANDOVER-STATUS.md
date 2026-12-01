# Phase 4 Part A: the hand-over of a transfer (status)

This covers dispatch, receipt, the completion step and the file copy. The sender's and receiver's steps up to
acceptance are in the transfer session's notes. Still to come here: the certificate, the public check page and the
notifications.

## Endpoints

| Method | Path | Permission | What |
|---|---|---|---|
| POST | /org-transfers/{id}/dispatch | TRANSFER_DISPATCH | Every asset scanned out, by item or by the code on it. Opens the hand-over movement and puts the transfer in transit. |
| POST | /org-transfers/{id}/receive | TRANSFER_RECEIVE | Lines of received, short or refused, in one call or several. Completes the transfer when every asset has an outcome. With no lines, completes an immediate hand-over left accepted. |
| POST | /org-transfers/{id}/files/{fileId}/retry | TRANSFER_VIEW (receiver) | Copies a file that was not copied, now. |

## How it works

- **Movement type `ORG_TRANSFER` (V46).** The sender's movement, from its branch to the receiving organisation (`org_transfer_id`, `to_organisation_name`, reference = the transfer number).
  - The transfer opens it already dispatched. On the movement itself only the expected date can change.
  - The gate pass and transfer note print "Transfer TR-…". The inventory shows "In transit to <organisation>".
  - A short item stays on the movement's exceptions list (Missing in transit) until the sender resolves it as found, claimed or written off. A found item comes back to its branch.
- **Dispatch** refuses assets still assigned to a custodian (409 `ASSET_IN_CUSTODY`), as disposal does.
- **Completion** (`TransferCompletion`) is the only step that writes into two organisations, and it runs as one transaction.
  - It runs in the system context: no Hibernate tenant, with the receiver bound and the transfer row locked. It binds the sender, then the receiver, flushing each side before binding the other.
  - It is reached only from receive (scan mode) or after the acceptance is committed (immediate mode).
  - A repeat does nothing: a completed transfer is left as it is, and a second receive gets 409 `TRANSFER_WRONG_STATUS`.
- **Lineage.** The sender's row is created if the asset had none. The receiver's row is one step after it, with the same `lineage_id`.
- **Copy job** (`TransferFileCopier`, every minute):
  - `org_transfer_files_due` (V46) names the transfers with files due.
  - The bytes are copied outside any transaction and checked against the checksum recorded when the file was chosen.
  - The copy goes to `org/<receiver>/media/transfer-<fileId>.<ext>` and is recorded on the receiver's new asset. The key is fixed per file, so running twice makes no duplicate.
  - Back-off is 1, 2, 4 … minutes, capped at 6 hours. After 10 attempts the file is `FAILED` until retried. A file the sender removed fails at once.

## Deviations from the spec, on purpose

- **Proceeds.** The spec says "the exit records proceeds". The price share is recorded as `proceeds` (with the currency) on the asset's `TRANSFERRED_OUT` event, not as an `asset_exit` row. An exit row would count the asset twice in the asset-flow report, which already has a TRANSFERRED_OUT line. Phase 7 reads it from the event.
- **The receiver's media rows** are created by the copy job when the bytes are copied, not as pending rows at completion. `media` needs a stored object (key, size, checksum). Until then `org_transfer_file.copy_status` says PENDING.
- **The outbox row** is replaced by the copy job polling `org_transfer_file`. The certificate is drawn on demand.
- **Typed codes.** A typed receiver code taken between acceptance and completion is replaced by a generated one (`codeReplaced` / `typedCode` on the events), so the hand-over cannot get stuck.
- **A mapping that no longer fits** at completion fails the receive with 409 `MAPPING_INVALID` (`itemId`, `cause`), for example when the branch has closed or the sector was switched off since acceptance. A mapped category cannot be deleted, and a hidden one is accepted. The receiver can map category, location, code and cost again while the transfer is ACCEPTED or IN_TRANSIT (the transfer session's PUT /mapping, f98c569). The branch cannot change.
- **An immediate hand-over** whose assets are still assigned to custodians stays ACCEPTED with 409 `ASSET_IN_CUSTODY` until the sender takes them back.

## Known limits

- **Actor on the sender's records.** They record the system as the actor: the TRANSFERRED_OUT events, the movement's steps and the audit entry. The receiving member is no member of the sender. The receiving organisation and the member who received (`receivedBy`) are in their data. The receiver's own records name the member.
- No database test of the cross-organisation steps here: integration tests run after Phase 4, when the user says. The three-organisation RLS checks are in `RowLevelSecurityTest` (the transfer session).
