package com.pointregister.transfer.application;

import com.pointregister.asset.application.AssetCodeService;
import com.pointregister.asset.application.AssetService;
import com.pointregister.catalogue.domain.AssetCategory;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.location.application.LocationService;
import com.pointregister.media.domain.Media;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.storage.Uploads;
import com.pointregister.transfer.domain.*;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.access.application.AccessService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.*;

/**
 * The receiver's side of a transfer, from the moment it is sent.
 * <ul>
 *   <li>The preview: the snapshot of each item (never the sender's asset id or files' keys) and the shared files,
 *       each with a short-lived link.</li>
 *   <li>The mapping: for each item the receiver's category, branch (the same for all), location, code (typed and
 *       checked free, or generated at completion from its pattern) and acquisition cost.</li>
 *   <li>Accept (every item mapped), reject (with a reason) or ask for changes (with a note). With an IMMEDIATE
 *       hand-over, accepting completes the transfer through {@link TransferHandover}, with the receiver's evidence.</li>
 *   <li>A transfer past its date has expired: nothing more can be done on it.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TransferReceiving {
    private final CrudService cs;
    private final TransferService transfers;
    private final AccessService access;
    private final BranchService branches;
    private final LocationService locations;
    private final AssetService assets;
    private final Uploads uploads;
    private final ObjectProvider<TransferHandover> handover;
    private final TransactionTemplate senderRead;

    public TransferReceiving(CrudService cs, TransferService transfers, AccessService access, BranchService branches,
                             LocationService locations, AssetService assets, Uploads uploads, ObjectProvider<TransferHandover> handover,
                             PlatformTransactionManager tm) {
        this.cs = cs;
        this.transfers = transfers;
        this.access = access;
        this.branches = branches;
        this.locations = locations;
        this.assets = assets;
        this.uploads = uploads;
        this.handover = handover;
        this.senderRead = new TransactionTemplate(tm);
        this.senderRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.senderRead.setReadOnly(true);
    }

    // ---- requests and views

    /** One item's mapping; {@code generateCode: true} (or no code) has the code generated at completion. */
    /** A null leaves the value as it is; {@code clearLocation} / {@code clearCost} empty it. */
    public record ItemMapping(UUID itemId, UUID categoryId, UUID locationId, String code, Boolean generateCode,
                              BigDecimal acquisitionCost, Boolean clearLocation, Boolean clearCost) {
    }

    public record Mapping(Long version, UUID branchId, List<ItemMapping> items) {
    }

    /** {@code evidenceMediaIds}: the receiver's own uploaded files, required to accept an IMMEDIATE hand-over. */
    public record Acceptance(Long version, String note, List<UUID> evidenceMediaIds) {
    }

    /** {@code copyStatus}: the receiver's copy once the transfer completed (FAILED: "File not copied", retry it). */
    public record PreviewFile(UUID id, String kind, String label, String contentType, Long size, String url,
                              OrgTransferFile.CopyStatus copyStatus) {
    }

    public record PreviewItem(UUID id, JsonNode snapshot, BigDecimal priceShare, OrgTransferItem.Status status, String conditionDispatch,
                              String conditionReceipt, UUID categoryId, UUID branchId, UUID locationId, String code,
                              boolean codeGenerated, BigDecimal acquisitionCost, UUID assetId, List<PreviewFile> files) {
    }

    public record Preview(TransferService.TransferView transfer, List<PreviewItem> items) {
    }

    // ---- reading

    /**
     * {@code GET /org-transfers/{id}/preview}: the receiver's view of the items and files. 404 {@code TRANSFER_NOT_FOUND}
     * for the sender (it reads its own items) and for anyone else.
     */
    public Preview preview(UUID id) {
        OrgTransfer t = transfers.visible(id);
        if (transfers.isSender(t)) throw TransferService.notFound();
        // the sender is reworking the items: what it changes is not sent until it is approved again
        if (TransferRules.effective(t.getStatus(), t.getExpiresAt(), AppTime.now()) == OrgTransfer.Status.CHANGES_REQUESTED) {
            return new Preview(transfers.view(t), List.of());
        }
        List<OrgTransferFile> files = OrgTransferFile.query(cs.getEm()).where(OrgTransferFile._transferId, t.getId())
                .andWhereIsNull(OrgTransferFile._deletedAt).orderByAsc(OrgTransferFile._createdAt).list();
        Map<UUID, String> links = links(t, files);
        Map<UUID, List<PreviewFile>> byItem = new HashMap<>();
        for (OrgTransferFile f : files) {
            byItem.computeIfAbsent(f.getItemId(), k -> new ArrayList<>()).add(new PreviewFile(f.getId(), f.getKind(), f.getLabel(),
                    f.getContentType(), f.getSize(), links.get(f.getId()), f.getCopyStatus()));
        }
        List<PreviewItem> items = transfers.items(t.getId()).stream().map(i -> new PreviewItem(i.getId(),
                TransferService.JSON.readTree(i.getSnapshot()), i.getPriceShare(), i.getStatus(), i.getConditionDispatch(),
                i.getConditionReceipt(), i.getTargetCategoryId(), i.getTargetBranchId(), i.getTargetLocationId(), i.getTargetCode(),
                i.isTargetCodeGenerated(), i.getAcquisitionCost(), i.getTargetAssetId(),
                byItem.getOrDefault(i.getId(), List.of()))).toList();
        return new Preview(transfers.view(t), items);
    }

    /**
     * Five-minute links to the shared files: the sender's own until they are copied, the receiver's copy after. The
     * sender's storage keys are read in a separate read-only transaction bound to the sender (row-level security hides
     * them from the receiver) and never leave the server.
     */
    private Map<UUID, String> links(OrgTransfer t, List<OrgTransferFile> files) {
        Map<UUID, String> out = new HashMap<>();
        List<OrgTransferFile> sourceFiles = new ArrayList<>();
        for (OrgTransferFile f : files) {
            if (f.getCopyStatus() == OrgTransferFile.CopyStatus.COPIED && f.getTargetMediaId() != null) {
                cs.findById(Media.class, f.getTargetMediaId()).ifPresent(m -> out.put(f.getId(), uploads.downloadUrl(m.getStorageKey())));
            } else if (!"VIDEO".equals(f.getKind())) {
                sourceFiles.add(f);
            }
        }
        if (sourceFiles.isEmpty()) return out;
        Map<UUID, UUID> mediaToFile = new HashMap<>();
        sourceFiles.forEach(f -> mediaToFile.put(f.getSourceMediaId(), f.getId()));
        Map<UUID, String> keys = SystemContext.run(() -> senderRead.execute(s -> {
            TenantSession.bind(cs.getEm(), t.getSenderOrgId(), null);
            Map<UUID, String> k = new HashMap<>();
            Media.query(cs.getEm()).whereIn(Media._id, List.copyOf(mediaToFile.keySet())).andWhereIsNull(Media._deletedAt).list()
                    .forEach(m -> k.put(m.getId(), m.getStorageKey()));
            return k;
        }));
        if (keys != null) keys.forEach((mediaId, key) -> out.put(mediaToFile.get(mediaId), uploads.downloadUrl(key)));
        return out;
    }

    // ---- deciding

    /**
     * {@code PUT /org-transfers/{id}/mapping}: the receiving branch and each item's category, location, code and cost.
     * Items not named keep their mapping. 400 {@code BRANCH_REQUIRED}, {@code ITEM_UNKNOWN}, {@code CATEGORY_HIDDEN},
     * {@code LOCATION_BRANCH_MISMATCH}, {@code CODE_INVALID}, {@code CODE_DUPLICATE} (twice in the transfer),
     * {@code PRICE_INVALID}; 404 {@code BRANCH_NOT_FOUND}, {@code CATEGORY_NOT_FOUND}, {@code LOCATION_NOT_FOUND}; 409
     * {@code CODE_IN_USE}, {@code TRANSFER_WRONG_STATUS}, {@code VERSION_CONFLICT}.
     * <p>
     * After acceptance (ACCEPTED, IN_TRANSIT) the items not yet received may still be re-mapped, so a category deleted,
     * a location closed or a code taken meanwhile does not leave the hand-over stuck; the branch stays the one accepted
     * (409 {@code BRANCH_LOCKED}), and a received item keeps its mapping (409 {@code ITEM_RECEIVED}).
     */
    @Transactional
    public Preview map(UUID id, Mapping in) {
        OrgTransfer t = theirs(id, in.version());
        TransferRules.requireStatus(t.getStatus(), EnumSet.of(OrgTransfer.Status.PENDING_RECEIVER, OrgTransfer.Status.ACCEPTED,
                OrgTransfer.Status.IN_TRANSIT));
        boolean accepted = t.getStatus() != OrgTransfer.Status.PENDING_RECEIVER;
        if (accepted && in.branchId() != null && !in.branchId().equals(t.getReceiverBranchId())) {
            throw new ApiError(HttpStatus.CONFLICT, "The receiving branch was set when the transfer was accepted.", "BRANCH_LOCKED");
        }
        UUID branch = in.branchId() != null ? in.branchId() : t.getReceiverBranchId();
        if (branch == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch the assets go to.", "BRANCH_REQUIRED");
        try {
            branches.getReachable(branch);
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
        }
        Map<UUID, OrgTransferItem> items = new LinkedHashMap<>();
        transfers.items(t.getId()).forEach(i -> items.put(i.getId(), i));
        // every check first
        List<ItemMapping> list = in.items() == null ? List.of() : in.items();
        for (ItemMapping m : list) {
            if (m.itemId() == null || !items.containsKey(m.itemId())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "An item is not one of this transfer's.", "ITEM_UNKNOWN");
            }
            if (items.get(m.itemId()).getStatus() != OrgTransferItem.Status.INCLUDED) {
                throw new ApiError(HttpStatus.CONFLICT, "This item was already received.", "ITEM_RECEIVED");
            }
            if (m.categoryId() != null) category(m.categoryId());
            if (m.locationId() != null) {
                LocationService.LocationRef ref = locations.requireUnderBranch(m.locationId(), branch);
                if (!ref.active()) throw new ApiError(HttpStatus.CONFLICT, "This location is closed.", "LOCATION_CLOSED");
            }
            TransferRules.money(m.acquisitionCost());
        }
        // the codes the items keep (not named here, or named without a code) count too
        Set<String> typed = new HashSet<>();
        Map<UUID, ItemMapping> named = new HashMap<>();
        list.forEach(m -> named.put(m.itemId(), m));
        for (OrgTransferItem i : items.values()) {
            ItemMapping m = named.get(i.getId());
            boolean keeps = m == null || (m.code() == null && !Boolean.TRUE.equals(m.generateCode()));
            if (keeps && i.getTargetCode() != null) typed.add(i.getTargetCode().toLowerCase(Locale.ROOT));
        }
        for (ItemMapping m : list) {
            String code = Boolean.TRUE.equals(m.generateCode()) ? null : m.code();
            if (code == null || code.isBlank()) continue;
            if (!typed.add(code.trim().toLowerCase(Locale.ROOT))) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The code " + code.trim() + " is given to two items.", "CODE_DUPLICATE");
            }
            UUID category = m.categoryId() != null ? m.categoryId() : items.get(m.itemId()).getTargetCategoryId();
            if (category == null) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the category before typing a code.", "CATEGORY_REQUIRED");
            }
            requireFree(code.trim(), category, branch);
        }
        // then the changes
        if (!branch.equals(t.getReceiverBranchId())) {
            t.setReceiverBranchId(branch);
            // a location belongs to one branch: those of another branch go
            items.values().forEach(i -> {
                if (i.getTargetBranchId() != null && !i.getTargetBranchId().equals(branch)) i.setTargetLocationId(null);
            });
        }
        items.values().forEach(i -> i.setTargetBranchId(branch));
        for (ItemMapping m : list) {
            OrgTransferItem i = items.get(m.itemId());
            if (m.categoryId() != null) i.setTargetCategoryId(m.categoryId());
            if (m.locationId() != null) i.setTargetLocationId(m.locationId());
            else if (Boolean.TRUE.equals(m.clearLocation())) i.setTargetLocationId(null);
            if (Boolean.TRUE.equals(m.generateCode())) {
                i.setTargetCode(null);
                i.setTargetCodeGenerated(true);
            } else if (m.code() != null) {
                i.setTargetCode(m.code().isBlank() ? null : m.code().trim());
                i.setTargetCodeGenerated(m.code().isBlank());
            }
            if (m.acquisitionCost() != null) i.setAcquisitionCost(m.acquisitionCost());
            else if (Boolean.TRUE.equals(m.clearCost())) i.setAcquisitionCost(null);
        }
        items.values().forEach(cs::save);
        cs.save(t);
        cs.flush();
        return preview(t.getId());
    }

    /**
     * {@code POST /org-transfers/{id}/accept}: every item mapped (400 {@code MAPPING_INCOMPLETE}, the items in
     * {@code data}); typed codes are checked again (409 {@code CODE_IN_USE}). An IMMEDIATE hand-over needs evidence (400
     * {@code EVIDENCE_REQUIRED}) and completes at once. 409 {@code TRANSFER_WRONG_STATUS}, {@code VERSION_CONFLICT}.
     */
    @Transactional
    public Preview accept(UUID id, Acceptance in) {
        OrgTransfer t = theirs(id, in == null ? null : in.version());
        TransferRules.requireMove(t.getStatus(), OrgTransfer.Status.ACCEPTED);
        List<UUID> evidence = in == null || in.evidenceMediaIds() == null ? List.of()
                : in.evidenceMediaIds().stream().filter(Objects::nonNull).distinct().toList();
        if (t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE && evidence.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Add the evidence of the hand-over (a signed note or photos).", "EVIDENCE_REQUIRED");
        }
        List<OrgTransferItem> items = transfers.items(t.getId());
        List<UUID> unmapped = items.stream().filter(i -> i.getTargetCategoryId() == null || i.getTargetBranchId() == null)
                .map(OrgTransferItem::getId).toList();
        if (t.getReceiverBranchId() == null || !unmapped.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Map every item to a category and the receiving branch first.", "MAPPING_INCOMPLETE",
                    Map.of("itemIds", unmapped));
        }
        // whoever accepts must reach the receiving branch, as whoever mapped did
        try {
            branches.getReachable(t.getReceiverBranchId());
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
        }
        Set<String> typed = new HashSet<>();
        for (OrgTransferItem i : items) {
            if (i.getTargetCode() != null && !typed.add(i.getTargetCode().toLowerCase(Locale.ROOT))) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The code " + i.getTargetCode() + " is given to two items.", "CODE_DUPLICATE");
            }
        }
        for (OrgTransferItem i : items) {
            if (i.getTargetCode() != null) requireFree(i.getTargetCode(), i.getTargetCategoryId(), i.getTargetBranchId());
            else i.setTargetCodeGenerated(true);
            if (i.getAcquisitionCost() == null && i.getPriceShare() != null) i.setAcquisitionCost(i.getPriceShare());
            cs.save(i);
        }
        String note = TransferRules.note(in == null ? null : in.note(), TransferRules.NOTE_MAX);
        transfers.decide(t, OrgTransferApproval.Side.RECEIVER, transfers.receiverRound(t), OrgTransferApproval.Decision.ACCEPTED, note);
        t.setStatus(OrgTransfer.Status.ACCEPTED);
        t.setAcceptedAt(AppTime.now());
        t.setAcceptedByMembershipId(CurrentUser.membershipId());
        cs.save(t);
        cs.flush();
        transfers.event(t, "ACCEPTED", OrgTransferEvent.Visibility.BOTH, note == null ? Map.of() : Map.of("note", note));
        transfers.audit(t, t.getReceiverOrgId(), "TRANSFER_ACCEPTED");
        if (t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE) {
            TransferHandover h = handover.getIfAvailable();
            if (h != null) h.completeImmediate(t.getId(), evidence);
        }
        return preview(t.getId());
    }

    /** {@code POST /org-transfers/{id}/reject}: with a reason (400 {@code NOTE_REQUIRED}); nothing stays with the receiver. */
    @Transactional
    public TransferService.TransferView reject(UUID id, TransferService.Decision in) {
        OrgTransfer t = theirs(id, in == null ? null : in.version());
        TransferRules.requireMove(t.getStatus(), OrgTransfer.Status.REJECTED);
        String note = required(in == null ? null : in.note(), "Say why the transfer is rejected.");
        transfers.decide(t, OrgTransferApproval.Side.RECEIVER, transfers.receiverRound(t), OrgTransferApproval.Decision.REJECTED, note);
        transfers.close(t, OrgTransfer.Status.REJECTED);
        t.setReceiverNote(note);
        cs.save(t);
        cs.flush();
        transfers.event(t, "REJECTED", OrgTransferEvent.Visibility.BOTH, Map.of("note", note));
        transfers.audit(t, t.getReceiverOrgId(), "TRANSFER_REJECTED");
        return transfers.view(t);
    }

    /** {@code POST /org-transfers/{id}/request-changes}: back to the sender with a note (400 {@code NOTE_REQUIRED}). */
    @Transactional
    public TransferService.TransferView requestChanges(UUID id, TransferService.Decision in) {
        OrgTransfer t = theirs(id, in == null ? null : in.version());
        TransferRules.requireMove(t.getStatus(), OrgTransfer.Status.CHANGES_REQUESTED);
        String note = required(in == null ? null : in.note(), "Say what should change.");
        transfers.decide(t, OrgTransferApproval.Side.RECEIVER, transfers.receiverRound(t), OrgTransferApproval.Decision.CHANGES_REQUESTED, note);
        t.setStatus(OrgTransfer.Status.CHANGES_REQUESTED);
        t.setReceiverNote(note);
        cs.save(t);
        cs.flush();
        transfers.event(t, "CHANGES_REQUESTED", OrgTransferEvent.Visibility.BOTH, Map.of("note", note));
        transfers.audit(t, t.getReceiverOrgId(), "TRANSFER_CHANGES_REQUESTED");
        return transfers.view(t);
    }

    // ---- helpers

    /** The transfer, on the receiver's side, at the version read; an expired one is closed first (409 after). */
    private OrgTransfer theirs(UUID id, Long version) {
        OrgTransfer t = transfers.visible(id);
        if (transfers.isSender(t)) throw TransferService.notFound();
        transfers.lockAt(t, version);
        transfers.expireIfDue(t);
        return t;
    }

    private AssetCategory category(UUID id) {
        AssetCategory c = AssetCategory.query(cs.getEm()).where(AssetCategory._id, id).andWhereIsNull(AssetCategory._deletedAt).execute();
        if (c == null || !access.sectorScope().reaches(c.getSectorCode())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
        }
        if (c.isHidden()) throw new ApiError(HttpStatus.BAD_REQUEST, "This category is hidden.", "CATEGORY_HIDDEN");
        return c;
    }

    /** 409 {@code CODE_IN_USE} when a typed code is taken in the receiver's scope; 400 {@code CODE_INVALID} when it does not fit. */
    private void requireFree(String code, UUID categoryId, UUID branchId) {
        AssetCodeService.Check check = assets.checkCode(code, categoryId, branchId, null);
        if (!check.valid()) throw new ApiError(HttpStatus.BAD_REQUEST, check.message() == null ? "This code does not fit." : check.message(),
                "CODE_INVALID");
        if (!check.available()) throw new ApiError(HttpStatus.CONFLICT, "The code " + code + " is already in use.", "CODE_IN_USE");
    }

    private static String required(String note, String message) {
        String n = TransferRules.note(note, TransferRules.NOTE_MAX);
        if (n == null) throw new ApiError(HttpStatus.BAD_REQUEST, message, "NOTE_REQUIRED");
        return n;
    }
}
