package com.pointregister.transfer.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.audit.application.AuditService;
import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.media.application.MediaService;
import com.pointregister.movement.application.MovementService;
import com.pointregister.transfer.domain.*;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The completion of a transfer: the only step that writes into two organisations at once. It runs in one database
 * transaction, in the system context (no Hibernate tenant), opened by {@link TransferHandoverService} for the
 * receiver's scan in (SCAN) or after the receiver's acceptance (IMMEDIATE), with the receiver bound and the transfer's
 * row locked. It is never called from anywhere else.
 * <ol>
 *   <li>The sender's side, bound to the sender: the hand-over movement settles (short items stay with the sender as a
 *       Missing in transit exception; refused ones come back); each received asset gets TRANSFERRED_OUT (read only,
 *       its code retired) with the receiver, the transfer number and its price share as proceeds; its lineage row is
 *       made if it had none; the sender's audit log.</li>
 *   <li>The receiver's side, bound to the receiver: each received asset is registered from the snapshot and the
 *       mapping (acquisition TRANSFER_IN, the sender's codes kept as EXTERNAL references, a TRANSFERRED_IN event), with
 *       its lineage row one step after the sender's; the evidence of an immediate hand-over is attached; the shared
 *       files are queued for the copy job; the transfer is COMPLETED with its public check code; the timeline and the
 *       receiver's audit log.</li>
 * </ol>
 * Each side's writes are flushed before the other organisation is bound, as row-level security checks every row
 * against the organisation bound when it is written. A completed transfer is left as it is, so a repeat is a no-op.
 */
@Component
class TransferCompletion {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CrudService cs;
    private final TransferService transfers;
    private final MovementService movements;
    private final AssetLedger ledger;
    private final AssetService assets;
    private final MediaService media;
    private final AccessService access;
    private final AuditService audit;

    private final List<com.pointregister.asset.application.AssetLeaving> leaving;

    TransferCompletion(CrudService cs, TransferService transfers, MovementService movements, AssetLedger ledger, AssetService assets,
                       MediaService media, AccessService access, AuditService audit,
                       List<com.pointregister.asset.application.AssetLeaving> leaving) {
        this.leaving = leaving;
        this.access = access;
        this.audit = audit;
        this.cs = cs;
        this.transfers = transfers;
        this.movements = movements;
        this.ledger = ledger;
        this.assets = assets;
        this.media = media;
    }

    /** Completes the locked transfer (see the class); {@code evidence}: an immediate hand-over's files, the receiver's. */
    void complete(OrgTransfer t, List<UUID> evidence) {
        if (t.getStatus() == OrgTransfer.Status.COMPLETED) return;
        boolean immediate = t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE;
        TransferRules.requireStatus(t.getStatus(), EnumSet.of(immediate ? OrgTransfer.Status.ACCEPTED : OrgTransfer.Status.IN_TRANSIT));
        TransferRules.requireMove(t.getStatus(), OrgTransfer.Status.COMPLETED);
        UUID receiver = t.getReceiverOrgId();
        UUID sender = t.getSenderOrgId();
        if (!receiver.equals(CurrentUser.organisationId())) throw TransferService.notFound();
        List<OrgTransferItem> items = transfers.items(t.getId());
        if (immediate) {
            // ownership changes on acceptance: every asset, as it was sent
            for (OrgTransferItem i : items) {
                i.setStatus(OrgTransferItem.Status.RECEIVED);
                if (i.getConditionReceipt() == null) i.setConditionReceipt(i.getConditionDispatch());
                cs.save(i);
            }
        } else if (items.stream().anyMatch(i -> i.getStatus() == OrgTransferItem.Status.INCLUDED)) {
            throw new ApiError(HttpStatus.CONFLICT, "Scan in or report every asset first.", "RECEIPT_INCOMPLETE");
        }
        List<OrgTransferItem> received = items.stream().filter(i -> i.getStatus() == OrgTransferItem.Status.RECEIVED).toList();
        UUID user = CurrentUser.id();
        OffsetDateTime now = AppTime.now();
        // both audit logs record the transfer as completed
        t.setStatus(OrgTransfer.Status.COMPLETED);
        t.setCompletedAt(now);
        t.setClosedAt(now);
        if (t.getPublicCode() == null) t.setPublicCode(HandoverRules.publicCode(RANDOM));
        cs.save(t);
        cs.flush();

        // ---- the sender's side: as the system (the receiving member is no member of the sender), named in the data
        String member = access.memberNames(List.of(CurrentUser.membershipId())).get(CurrentUser.membershipId());
        SecurityContext signedIn = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
        Map<UUID, HandoverRules.Lineage> lineage = new HashMap<>();
        List<Map<String, Object>> approvers;
        try {
            approvers = senderSide(t, items, received, immediate, member, lineage);
        } finally {
            SecurityContextHolder.setContext(signedIn);
        }

        // ---- the receiver's side
        TenantSession.bind(cs.getEm(), receiver, user);
        UUID firstAsset = null;
        int replaced = 0;
        for (OrgTransferItem i : received) {
            JsonNode snapshot = TransferService.JSON.readTree(i.getSnapshot());
            Map<String, Object> eventData = new LinkedHashMap<>();
            eventData.put("transferId", t.getId().toString());
            eventData.put("number", t.getNumber());
            eventData.put("sender", t.getSenderOrgName());
            eventData.put("senderCode", t.getSenderOrgCode());
            eventData.put("externalCode", text(snapshot, "externalCode"));
            eventData.put("reason", t.getReason().name());
            Asset.Condition atReceipt = condition(i.getConditionReceipt());
            if (atReceipt == null) atReceipt = condition(text(snapshot, "condition"));
            AssetService.TransferredIn asset;
            try {
                asset = assets.registerTransferIn(new AssetService.TransferIn(i.getTargetCategoryId(),
                        i.getTargetBranchId() != null ? i.getTargetBranchId() : t.getReceiverBranchId(), i.getTargetLocationId(),
                        i.isTargetCodeGenerated() ? null : i.getTargetCode(), text(snapshot, "name"), atReceipt, atReceipt,
                        i.getAcquisitionCost(), t.getCurrency(), t.getSenderOrgName(), attributes(snapshot),
                        // per item: the sender's codes may repeat across its sectors or branches
                        "X:" + t.getSenderOrgCode() + ":" + i.getId(), HandoverRules.codes(snapshot), eventData));
            } catch (ApiError e) {
                // the mapping no longer fits (the branch closed or the sector switched off since acceptance): map again
                throw new ApiError(HttpStatus.CONFLICT, "The mapping of " + text(snapshot, "name") + " no longer fits: " + e.getMessage(),
                        "MAPPING_INVALID", Map.of("itemId", i.getId(), "cause", e.getDetails() == null ? "" : e.getDetails()));
            }
            if (asset.codeReplaced()) replaced++;
            if (firstAsset == null) firstAsset = asset.id();
            i.setTargetAssetId(asset.id());
            i.setTargetCode(asset.code());
            cs.save(i);
            HandoverRules.Lineage next = lineage.get(i.getId()).next();
            AssetLineage row = new AssetLineage();
            row.setId(JavaUtils.genId());
            row.setOrganisationId(receiver);
            row.setLineageId(next.lineageId());
            row.setAssetId(asset.id());
            row.setSequence(next.sequence());
            row.setFromTransferId(t.getId());
            cs.save(row);
        }
        if (firstAsset != null) {
            // the evidence of an immediate hand-over stays with the first record, as locked evidence
            for (UUID m : evidence == null ? List.<UUID>of() : evidence) media.attach(m, "asset", firstAsset, true);
        }
        // the shared files of what arrived go to the copy job
        Set<UUID> arrived = new HashSet<>();
        received.forEach(i -> arrived.add(i.getId()));
        for (OrgTransferFile f : OrgTransferFile.query(cs.getEm()).where(OrgTransferFile._transferId, t.getId())
                .andWhereIsNull(OrgTransferFile._deletedAt).list()) {
            if (!arrived.contains(f.getItemId()) || f.getCopyStatus() == OrgTransferFile.CopyStatus.COPIED) continue;
            f.setCopyStatus(OrgTransferFile.CopyStatus.PENDING);
            f.setNextAttemptAt(now);
            cs.save(f);
        }
        cs.flush();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("received", received.size());
        data.put("short", items.stream().filter(i -> i.getStatus() == OrgTransferItem.Status.SHORT).count());
        data.put("refused", items.stream().filter(i -> i.getStatus() == OrgTransferItem.Status.REFUSED).count());
        if (replaced > 0) data.put("codesReplaced", replaced);
        // who approved and who accepted, for the certificate both sides print (each side reads only its own approvals)
        data.put("approvedBy", approvers);
        OrgTransferApproval accepted = OrgTransferApproval.query(cs.getEm()).where(OrgTransferApproval._transferId, t.getId())
                .andWhere(OrgTransferApproval._side, OrgTransferApproval.Side.RECEIVER)
                .andWhere(OrgTransferApproval._decision, OrgTransferApproval.Decision.ACCEPTED)
                .orderByDesc(OrgTransferApproval._decidedAt).list().stream().findFirst().orElse(null);
        if (accepted != null) data.put("acceptedBy", decision(accepted));
        transfers.event(t, "COMPLETED", OrgTransferEvent.Visibility.BOTH, data);
        transfers.audit(t, receiver, "TRANSFER_COMPLETED");
    }

    /**
     * The sender's side, bound to the sender with nobody signed in: its ledger, movement steps and audit log record the
     * system as the actor, with the receiving organisation and {@code member} (who received) in the data. Fills
     * {@code lineage} with each received item's lineage on the sender's side; returns the sender's approvers (name, day).
     */
    private List<Map<String, Object>> senderSide(OrgTransfer t, List<OrgTransferItem> items, List<OrgTransferItem> received,
                                                 boolean immediate, String member, Map<UUID, HandoverRules.Lineage> lineage) {
        UUID sender = t.getSenderOrgId();
        TenantSession.bind(cs.getEm(), sender, null);
        if (!immediate && t.getMovementId() != null) {
            movements.settleTransfer(t.getMovementId(), items.stream().map(i -> new MovementService.TransferLine(i.getSourceAssetId(),
                    switch (i.getStatus()) {
                        case SHORT -> MovementService.TransferOutcome.SHORT;
                        case REFUSED -> MovementService.TransferOutcome.REFUSED;
                        default -> MovementService.TransferOutcome.RECEIVED;
                    }, condition(i.getConditionReceipt()), null)).toList());
        }
        if (immediate) {
            // nothing was scanned out: an asset still assigned to a custodian cannot leave (the sender takes it back first)
            long inCustody = received.stream().filter(i -> ledger.find(i.getSourceAssetId()).custodianMembershipId() != null).count();
            if (inCustody > 0) {
                throw new ApiError(HttpStatus.CONFLICT, inCustody + " of the assets are still assigned to custodians at "
                        + t.getSenderOrgName() + ": they take them back, then the hand-over completes.", "ASSET_IN_CUSTODY");
            }
        }
        for (OrgTransferItem i : received) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("transferId", t.getId().toString());
            data.put("number", t.getNumber());
            data.put("receiver", t.getReceiverOrgName());
            data.put("receiverCode", t.getReceiverOrgCode());
            data.put("reason", t.getReason().name());
            // the exit's proceeds (Phase 7 works out the gain or loss): the item's price share, nothing for a gift
            data.put("proceeds", i.getPriceShare() == null ? java.math.BigDecimal.ZERO : i.getPriceShare());
            data.put("currency", t.getCurrency());
            if (member != null) data.put("receivedBy", member);
            // the books close as a disposal at the price share (Phase 7): steps 4 and 5 of the disposal workflow
            for (com.pointregister.asset.application.AssetLeaving l : leaving) {
                l.leaving(new com.pointregister.asset.application.AssetLeaving.Leaving(sender, i.getSourceAssetId(), AppTime.today(),
                        i.getPriceShare() == null ? java.math.BigDecimal.ZERO : i.getPriceShare(), t.getCurrency(),
                        com.pointregister.asset.application.AssetLeaving.Source.TRANSFER, t.getId(), t.getNumber(), t.getReason().name(),
                        "Transferred to " + t.getReceiverOrgName(), t.getReceiverOrgName()));
            }
            ledger.apply(i.getSourceAssetId(), AssetEventType.TRANSFERRED_OUT, AssetLedger.Change.none().withStatus(Asset.Status.TRANSFERRED_OUT), data);
            lineage.put(i.getId(), senderLineage(sender, i.getSourceAssetId()));
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("number", t.getNumber());
        entry.put("status", t.getStatus().name());
        entry.put("receiver", t.getReceiverOrgName());
        entry.put("receiverCode", t.getReceiverOrgCode());
        if (member != null) entry.put("receivedBy", member);
        audit.record(sender, null, "TRANSFER_COMPLETED", "org_transfer", t.getId(), entry);
        cs.flush();
        // the approvals that sent it: the last round's
        List<OrgTransferApproval> approved = OrgTransferApproval.query(cs.getEm()).where(OrgTransferApproval._transferId, t.getId())
                .andWhere(OrgTransferApproval._side, OrgTransferApproval.Side.SENDER)
                .andWhere(OrgTransferApproval._decision, OrgTransferApproval.Decision.APPROVED)
                .orderByAsc(OrgTransferApproval._decidedAt).list();
        int round = approved.stream().mapToInt(OrgTransferApproval::getRound).max().orElse(0);
        return approved.stream().filter(a -> a.getRound() == round).map(TransferCompletion::decision).toList();
    }

    /** A decision as the certificate names it: the member's name and the day. */
    private static Map<String, Object> decision(OrgTransferApproval a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", a.getMemberName() == null ? "" : a.getMemberName());
        m.put("at", a.getDecidedAt() == null ? null : a.getDecidedAt().toString());
        return m;
    }

    /**
     * The sender's lineage of the asset: its row if it came by an earlier transfer (or has one already), else a new
     * chain starting with it. Bound to the sender.
     */
    private HandoverRules.Lineage senderLineage(UUID sender, UUID assetId) {
        AssetLineage row = AssetLineage.query(cs.getEm()).where(AssetLineage._assetId, assetId).andWhereIsNull(AssetLineage._deletedAt).execute();
        if (row == null) {
            row = new AssetLineage();
            row.setId(JavaUtils.genId());
            row.setOrganisationId(sender);
            row.setLineageId(JavaUtils.genId());
            row.setAssetId(assetId);
            row.setSequence(1);
            cs.save(row);
        }
        return new HandoverRules.Lineage(row.getLineageId(), row.getSequence());
    }

    /** The shared identity and specifications, as the receiver's attributes (its category keeps what it has fields for). */
    static ObjectNode attributes(JsonNode snapshot) {
        ObjectNode out = TransferService.JSON.createObjectNode();
        for (String part : List.of("specifications", "identity")) {
            JsonNode n = snapshot == null ? null : snapshot.get(part);
            if (n != null && n.isObject()) n.properties().forEach(e -> out.set(e.getKey(), e.getValue()));
        }
        return out;
    }

    private static String text(JsonNode snapshot, String key) {
        JsonNode n = snapshot == null ? null : snapshot.get(key);
        return n == null || n.isNull() ? null : n.asString();
    }

    private static Asset.Condition condition(String value) {
        if (value == null) return null;
        try {
            return Asset.Condition.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
