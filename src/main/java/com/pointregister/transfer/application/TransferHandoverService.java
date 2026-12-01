package com.pointregister.transfer.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.domain.Asset;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.media.domain.Media;
import com.pointregister.movement.application.MovementService;
import com.pointregister.transfer.domain.*;
import com.pointregister.utils.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.*;

/**
 * The hand-over of an accepted transfer, through a Phase 3 movement (type ORG_TRANSFER).
 * <ul>
 *   <li>Dispatch (the sender): every asset scanned out, by its item or the code printed on it; the movement opens
 *       and dispatches them (IN_TRANSIT; the gate pass and transfer note print the transfer number) and the transfer is
 *       IN_TRANSIT.</li>
 *   <li>Receive (the receiver): each asset scanned in as received (its condition; damaged but accepted is received
 *       with its condition), short (it did not arrive) or refused (back to the sender, with why), in one call or
 *       several. Once every asset has an outcome the transfer completes ({@link TransferCompletion}), in the same
 *       transaction.</li>
 *   <li>An IMMEDIATE hand-over has nothing to scan: it completes once the receiver's acceptance is committed
 *       ({@link #completeImmediate}); if that fails, the transfer stays ACCEPTED and a receive with no lines completes
 *       it.</li>
 * </ul>
 * The receiver's step runs in the system context with the receiver bound (the completion then binds each side in
 * turn), so it opens its own transaction: called from inside another one, its work is committed on its own.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TransferHandoverService implements TransferHandover {
    private static final Logger log = LoggerFactory.getLogger(TransferHandoverService.class);
    static final String EVIDENCE_EVENT = "HANDOVER_EVIDENCE";

    private final CrudService cs;
    private final TransferService transfers;
    private final MovementService movements;
    private final AssetLedger ledger;
    private final TransferCompletion completion;
    private final TransferFileCopier copier;
    private final TransactionTemplate system;

    public TransferHandoverService(CrudService cs, TransferService transfers, MovementService movements, AssetLedger ledger,
                                   TransferCompletion completion, TransferFileCopier copier, PlatformTransactionManager tm) {
        this.cs = cs;
        this.transfers = transfers;
        this.movements = movements;
        this.ledger = ledger;
        this.completion = completion;
        this.copier = copier;
        this.system = new TransactionTemplate(tm);
        this.system.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ---- requests

    /** An asset scanned: its item, or the code printed on it (the sender's asset or tag code). */
    public record Scan(UUID itemId, String code, Asset.Condition condition, String note) {
    }

    public record Dispatch(Long version, List<Scan> items, String carrier, String vehicleRegistration, String waybillNumber,
                           LocalDate expectedOn, Double latitude, Double longitude) {
    }

    /** RECEIVED (the default; damaged but accepted: received with its condition), SHORT (did not arrive), REFUSED (sent back, with why). */
    public enum Outcome { RECEIVED, SHORT, REFUSED }

    public record ReceiptLine(UUID itemId, String code, Outcome outcome, Asset.Condition condition, String note) {
    }

    public record Receipt(Long version, List<ReceiptLine> items, Double latitude, Double longitude) {
    }

    // ---- dispatch (the sender)

    /**
     * {@code POST /org-transfers/{id}/dispatch}: every asset scanned out at once. 400 {@code ITEMS_NOT_SCANNED} (the
     * missing items in {@code data}), {@code ITEM_UNKNOWN}, {@code ITEMS_INVALID}, {@code DATE_INVALID},
     * {@code GPS_INVALID}; 404 {@code TRANSFER_NOT_FOUND} (the receiver, or out of reach); 409
     * {@code TRANSFER_WRONG_STATUS}, {@code HANDOVER_IMMEDIATE}, {@code ASSET_HELD}, {@code ASSET_NOT_MOVABLE},
     * {@code VERSION_CONFLICT}.
     */
    @Transactional
    public TransferService.TransferView dispatch(UUID id, Dispatch in) {
        OrgTransfer t = transfers.visible(id);
        if (!transfers.isSender(t)) throw TransferService.notFound();
        transfers.lockAt(t, in == null ? null : in.version());
        if (t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE) {
            throw new ApiError(HttpStatus.CONFLICT, "This transfer changes hands on acceptance: there is nothing to dispatch.",
                    "HANDOVER_IMMEDIATE");
        }
        TransferRules.requireMove(t.getStatus(), OrgTransfer.Status.IN_TRANSIT);
        List<OrgTransferItem> items = transfers.items(t.getId());
        Map<UUID, Scan> scans = HandoverRules.match(codesOf(items), in.items(), Scan::itemId, Scan::code);
        List<UUID> missing = items.stream().map(OrgTransferItem::getId).filter(i -> !scans.containsKey(i)).toList();
        if (!missing.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Scan every asset of the transfer.", "ITEMS_NOT_SCANNED", Map.of("itemIds", missing));
        }
        List<UUID> assetIds = items.stream().map(OrgTransferItem::getSourceAssetId).toList();
        // the transfer holds its assets itself: nothing else may (custody, a stock-take, another movement)
        ledger.requireFree(assetIds, AssetHold.Purpose.MOVE, TransferService.HOLD_KIND, t.getId());
        List<MovementService.ScannedItem> scanned = new ArrayList<>();
        for (OrgTransferItem i : items) {
            Scan s = scans.get(i.getId());
            scanned.add(new MovementService.ScannedItem(i.getSourceAssetId(), s.condition(), null, s.note()));
        }
        MovementService.TransferMovement movement = movements.openForTransfer(new MovementService.TransferDispatch(t.getId(),
                t.getNumber(), t.getReceiverOrgName(), t.getSenderBranchId(), scanned, in.carrier(), in.vehicleRegistration(),
                in.waybillNumber(), in.expectedOn(), in.latitude(), in.longitude()));
        for (OrgTransferItem i : items) {
            Scan s = scans.get(i.getId());
            if (s.condition() != null) {
                i.setConditionDispatch(s.condition().name());
                cs.save(i);
            }
        }
        t.setMovementId(movement.id());
        t.setStatus(OrgTransfer.Status.IN_TRANSIT);
        cs.save(t);
        cs.flush();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items.size());
        if (in.carrier() != null && !in.carrier().isBlank()) data.put("carrier", in.carrier().trim());
        if (in.waybillNumber() != null && !in.waybillNumber().isBlank()) data.put("waybill", in.waybillNumber().trim());
        transfers.event(t, "DISPATCHED", OrgTransferEvent.Visibility.BOTH, data);
        transfers.event(t, "MOVEMENT_OPENED", OrgTransferEvent.Visibility.SENDER, Map.of("movementId", movement.id().toString(),
                "movementNumber", movement.number()));
        transfers.audit(t, t.getSenderOrgId(), "TRANSFER_DISPATCHED");
        return transfers.view(t);
    }

    // ---- receive (the receiver)

    /**
     * {@code POST /org-transfers/{id}/receive}: assets scanned in, reported short or refused; the transfer completes
     * when the last one has its outcome. An IMMEDIATE transfer left ACCEPTED is completed by a receive with no lines.
     * 400 {@code ITEMS_NOT_SCANNED} (no line), {@code ITEM_UNKNOWN}, {@code ITEMS_INVALID}, {@code NOTE_REQUIRED}
     * (refused), {@code CONDITION_NOT_ALLOWED} (short); 404 {@code TRANSFER_NOT_FOUND} (the sender, or out of reach);
     * 409 {@code ITEM_ALREADY_RECEIVED}, {@code TRANSFER_WRONG_STATUS}, {@code VERSION_CONFLICT}.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TransferService.TransferView receive(UUID id, Receipt in) {
        UUID org = CurrentUser.organisationId();
        UUID user = CurrentUser.id();
        return SystemContext.run(() -> system.execute(status -> {
            TenantSession.bind(cs.getEm(), org, user);
            OrgTransfer t = transfers.visible(id);
            if (transfers.isSender(t)) throw TransferService.notFound();
            transfers.lockAt(t, in == null ? null : in.version());
            transfers.expireIfDue(t);
            List<ReceiptLine> lines = in == null || in.items() == null ? List.of() : in.items();
            if (t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE) {
                TransferRules.requireStatus(t.getStatus(), EnumSet.of(OrgTransfer.Status.ACCEPTED));
                if (!lines.isEmpty()) {
                    throw new ApiError(HttpStatus.CONFLICT, "This transfer changes hands on acceptance: there is nothing to scan.",
                            "HANDOVER_IMMEDIATE");
                }
                completion.complete(t, evidence(t));
                return transfers.view(t);
            }
            TransferRules.requireStatus(t.getStatus(), EnumSet.of(OrgTransfer.Status.IN_TRANSIT));
            List<OrgTransferItem> items = transfers.items(t.getId());
            Map<UUID, ReceiptLine> matched = HandoverRules.match(codesOf(items), lines, ReceiptLine::itemId, ReceiptLine::code);
            Map<UUID, OrgTransferItem> byId = new HashMap<>();
            items.forEach(i -> byId.put(i.getId(), i));
            List<UUID> done = matched.keySet().stream().filter(i -> byId.get(i).getStatus() != OrgTransferItem.Status.INCLUDED).toList();
            if (!done.isEmpty()) {
                throw new ApiError(HttpStatus.CONFLICT, "Some assets were already scanned in or reported.", "ITEM_ALREADY_RECEIVED",
                        Map.of("itemIds", done));
            }
            HandoverRules.checkPlace(in == null ? null : in.latitude(), in == null ? null : in.longitude());
            List<Map<String, Object>> recorded = new ArrayList<>();
            int[] counts = new int[3];
            for (Map.Entry<UUID, ReceiptLine> e : matched.entrySet()) {
                ReceiptLine line = e.getValue();
                Outcome outcome = line.outcome() == null ? Outcome.RECEIVED : line.outcome();
                String note = HandoverRules.checkLine(HandoverRules.Outcome.valueOf(outcome.name()), line.condition() != null, line.note());
                OrgTransferItem item = byId.get(e.getKey());
                item.setStatus(OrgTransferItem.Status.valueOf(outcome.name()));
                if (line.condition() != null) item.setConditionReceipt(line.condition().name());
                else if (outcome == Outcome.RECEIVED) item.setConditionReceipt(item.getConditionDispatch());
                cs.save(item);
                counts[outcome.ordinal()]++;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("itemId", item.getId().toString());
                r.put("outcome", outcome.name());
                if (item.getConditionReceipt() != null) r.put("condition", item.getConditionReceipt());
                if (note != null) r.put("note", note);
                recorded.add(r);
            }
            boolean complete = items.stream().noneMatch(i -> i.getStatus() == OrgTransferItem.Status.INCLUDED);
            if (matched.isEmpty() && !complete) throw new ApiError(HttpStatus.BAD_REQUEST, "Scan at least one asset.", "ITEMS_NOT_SCANNED");
            cs.flush();
            if (!matched.isEmpty()) {
                transfers.event(t, "RECEIPT_RECORDED", OrgTransferEvent.Visibility.BOTH, Map.of("received", counts[0], "short", counts[1],
                        "refused", counts[2], "lines", recorded));
            }
            if (complete) completion.complete(t, List.of());
            return transfers.view(t);
        }));
    }

    // ---- an immediate hand-over (the receiver's acceptance)

    /**
     * Called by the receiver's acceptance of an IMMEDIATE transfer, in its transaction: the evidence must be the
     * accepter's own uploads, not yet on any record (404 {@code MEDIA_NOT_FOUND}); it is kept on the receiver's
     * timeline, and the completion runs once the acceptance is committed, in a transaction of its own. If it fails
     * there, the transfer stays ACCEPTED (logged) and a receive with no lines completes it.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void completeImmediate(UUID transferId, List<UUID> evidenceMediaIds) {
        List<UUID> evidence = evidenceMediaIds == null ? List.of() : evidenceMediaIds.stream().filter(Objects::nonNull).distinct().toList();
        if (!evidence.isEmpty()) {
            long mine = Media.query(cs.getEm()).whereIn(Media._id, evidence).andWhere(Media._uploadedBy, CurrentUser.id())
                    .andWhereIsNull(Media._targetId).andWhereIsNull(Media._deletedAt).count();
            if (mine != evidence.size()) throw new ApiError(HttpStatus.NOT_FOUND, "Evidence file not found", "MEDIA_NOT_FOUND");
        }
        OrgTransfer t = transfers.visible(transferId);
        transfers.event(t, EVIDENCE_EVENT, OrgTransferEvent.Visibility.RECEIVER,
                Map.of("mediaIds", evidence.stream().map(UUID::toString).toList()));
        UUID org = CurrentUser.organisationId();
        UUID user = CurrentUser.id();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    SystemContext.run(() -> system.execute(status -> {
                        TenantSession.bind(cs.getEm(), org, user);
                        OrgTransfer locked = transfers.visible(transferId);
                        cs.getEm().refresh(locked, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
                        if (locked.getStatus() == OrgTransfer.Status.ACCEPTED) completion.complete(locked, evidence);
                        return null;
                    }));
                } catch (RuntimeException e) {
                    log.warn("Transfer {}: the immediate hand-over did not complete; it stays accepted until a receive completes it", transferId, e);
                }
            }
        });
    }

    // ---- the shared files (the receiver)

    /**
     * {@code POST /org-transfers/{id}/files/{fileId}/retry}: copies a file that was not copied ("File not copied"),
     * now, with its attempts counted afresh. 404 {@code TRANSFER_NOT_FOUND} (the sender, or out of reach),
     * {@code FILE_NOT_FOUND}; 409 {@code TRANSFER_WRONG_STATUS} (not completed), {@code FILE_COPIED}.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TransferService.FileView retryFile(UUID id, UUID fileId) {
        UUID org = CurrentUser.organisationId();
        UUID user = CurrentUser.id();
        OrgTransfer sides = SystemContext.run(() -> system.execute(status -> {
            TenantSession.bind(cs.getEm(), org, user);
            OrgTransfer t = transfers.visible(id);
            if (transfers.isSender(t)) throw TransferService.notFound();
            TransferRules.requireStatus(t.getStatus(), EnumSet.of(OrgTransfer.Status.COMPLETED));
            OrgTransferFile f = file(t, fileId);
            if (f.getCopyStatus() == OrgTransferFile.CopyStatus.COPIED) {
                throw new ApiError(HttpStatus.CONFLICT, "This file is already copied.", "FILE_COPIED");
            }
            OrgTransferItem item = cs.findById(OrgTransferItem.class, f.getItemId()).orElse(null);
            if (item == null || item.getTargetAssetId() == null) throw fileNotFound();
            f.setCopyStatus(OrgTransferFile.CopyStatus.PENDING);
            f.setAttempts(0);
            f.setLastError(null);
            f.setNextAttemptAt(com.pointregister.utils.AppTime.now());
            cs.save(f);
            cs.flush();
            return t;
        }));
        copier.copy(fileId, sides.getSenderOrgId(), sides.getReceiverOrgId());
        return SystemContext.run(() -> system.execute(status -> {
            TenantSession.bind(cs.getEm(), org, user);
            OrgTransferFile f = file(transfers.visible(id), fileId);
            return new TransferService.FileView(f.getId(), f.getTargetMediaId(), f.getKind(), f.getLabel(), f.getContentType(), f.getSize(),
                    f.getCopyStatus());
        }));
    }

    private OrgTransferFile file(OrgTransfer t, UUID fileId) {
        OrgTransferFile f = fileId == null ? null : cs.findById(OrgTransferFile.class, fileId).orElse(null);
        if (f == null || f.getDeletedAt() != null || !f.getTransferId().equals(t.getId())) throw fileNotFound();
        return f;
    }

    private static ApiError fileNotFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "File not found", "FILE_NOT_FOUND");
    }

    // ---- helpers

    /** Each item's printed codes, from its snapshot. */
    private static Map<UUID, List<String>> codesOf(List<OrgTransferItem> items) {
        Map<UUID, List<String>> out = new LinkedHashMap<>();
        for (OrgTransferItem i : items) {
            JsonNode snapshot = i.getSnapshot() == null ? null : TransferService.JSON.readTree(i.getSnapshot());
            out.put(i.getId(), HandoverRules.codes(snapshot));
        }
        return out;
    }

    /** The evidence the acceptance named (the last one recorded), for a completion retried later. */
    private List<UUID> evidence(OrgTransfer t) {
        List<OrgTransferEvent> events = OrgTransferEvent.query(cs.getEm()).where(OrgTransferEvent._transferId, t.getId())
                .andWhere(OrgTransferEvent._type, EVIDENCE_EVENT).orderByDesc(OrgTransferEvent._at).list();
        if (events.isEmpty()) return List.of();
        List<UUID> out = new ArrayList<>();
        TransferService.JSON.readTree(events.getFirst().getData()).path("mediaIds").forEach(n -> out.add(UUID.fromString(n.asString())));
        // only the caller's own unattached uploads can be attached for them; the rest stay named on the timeline
        if (out.isEmpty()) return out;
        Set<UUID> free = new HashSet<>();
        Media.query(cs.getEm()).whereIn(Media._id, out).andWhere(Media._uploadedBy, CurrentUser.id()).andWhereIsNull(Media._targetId)
                .andWhereIsNull(Media._deletedAt).list()
                .forEach(m -> free.add(m.getId()));
        return out.stream().filter(free::contains).toList();
    }
}
