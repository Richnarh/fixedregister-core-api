package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Custody: who holds an asset.
 * <ul>
 *   <li>An ASSIGNMENT lasts until the asset is returned; a CHECKOUT is a loan due back on a date. One is open per asset.</li>
 *   <li>Handing out needs the asset in use or in store, not held by a movement, stock-take or exit, and with no holder
 *       yet (409 {@code ASSET_IN_CUSTODY}). It sets the custodian (and in use) through the ledger: ASSIGNED or
 *       CHECKED_OUT; coming back clears it: RETURNED or CHECKED_IN.</li>
 *   <li>The signed acknowledgement: a signature captured at hand-over (or return) is attached, locked, to that event;
 *       the custodian can also acknowledge from their own account.</li>
 *   <li>Writes send the asset's version they read (409 {@code VERSION_CONFLICT}).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class CustodyService {
    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final AssetService assets;
    private final BranchSubtree subtree;

    public CustodyService(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger, AssetService assets,
                          BranchSubtree subtree) {
        this.subtree = subtree;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.assets = assets;
    }

    /** Handing an asset to a member. {@code dueAt} is for a check-out only. */
    public record HandOut(Long version, UUID membershipId, OffsetDateTime dueAt, Asset.Condition condition, String note,
                          UUID signatureMediaId) {
    }

    /** Taking it back; {@code status} is the status it comes back in (unchanged when left out). */
    public record TakeBack(Long version, Asset.Condition condition, Asset.Status status, String note, UUID signatureMediaId) {
    }

    public record CustodyView(UUID id, UUID assetId, String assetCode, String assetName, UUID membershipId,
                              CustodyAssignment.Kind kind, OffsetDateTime outAt, OffsetDateTime dueAt, boolean overdue,
                              Asset.Condition outCondition, String outNote, UUID outEventId, OffsetDateTime acknowledgedAt,
                              OffsetDateTime returnedAt, Asset.Condition returnCondition, String returnNote,
                              UUID returnEventId) {
    }

    /** The asset after the step, and the custody record (null when a custodian set on the form had none). */
    public record Result(AssetService.AssetView asset, CustodyView custody) {
    }

    // ---- writing

    /**
     * {@code POST /assets/{id}/assign}. 400 {@code MEMBER_REQUIRED}, {@code VERSION_REQUIRED}, {@code CUSTODIAN_INACTIVE},
     * {@code NOTE_TOO_LONG}; 404 {@code ASSET_NOT_FOUND}, {@code NOT_FOUND} (member); 409 {@code VERSION_CONFLICT},
     * {@code ASSET_HELD}, {@code ASSET_NOT_AVAILABLE}, {@code ASSET_IN_CUSTODY}; then the checks of attaching the signature.
     */
    @Transactional
    public Result assign(UUID assetId, HandOut in) {
        return handOut(assetId, in, CustodyAssignment.Kind.ASSIGNMENT);
    }

    /** {@code POST /assets/{id}/checkout}: as {@link #assign}, with a due date (400 {@code DUE_DATE_REQUIRED}, ...). */
    @Transactional
    public Result checkout(UUID assetId, HandOut in) {
        return handOut(assetId, in, CustodyAssignment.Kind.CHECKOUT);
    }

    /**
     * {@code POST /assets/{id}/return}: ends an assignment. 409 {@code NOT_IN_CUSTODY}, {@code CUSTODY_KIND_MISMATCH}
     * (it is checked out), and as {@link #assign}. An asset whose custodian was set on the form, with no assignment,
     * is returned too.
     */
    @Transactional
    public Result returnAsset(UUID assetId, TakeBack in) {
        return takeBack(assetId, in, CustodyAssignment.Kind.ASSIGNMENT);
    }

    /** {@code POST /assets/{id}/checkin}: ends a check-out; as {@link #returnAsset}. */
    @Transactional
    public Result checkin(UUID assetId, TakeBack in) {
        return takeBack(assetId, in, CustodyAssignment.Kind.CHECKOUT);
    }

    /**
     * The custodian acknowledges holding the asset, from their own account. 404 {@code CUSTODY_NOT_FOUND} for anyone
     * else's; 409 {@code CUSTODY_CLOSED} once returned. Acknowledging twice changes nothing.
     */
    @Transactional
    public CustodyView acknowledge(UUID custodyId) {
        CustodyAssignment c = CustodyAssignment.query(cs.getEm()).where(CustodyAssignment._id, custodyId)
                .andWhereIsNull(CustodyAssignment._deletedAt).execute();
        if (c == null || !c.getMembershipId().equals(CurrentUser.membershipId())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Custody record not found", "CUSTODY_NOT_FOUND");
        }
        if (c.getReturnedAt() != null) throw new ApiError(HttpStatus.CONFLICT, "This asset was already returned.", "CUSTODY_CLOSED");
        if (c.getAcknowledgedAt() == null) {
            c.setAcknowledgedAt(AppTime.now());
            cs.save(c);
            cs.flush();
        }
        return views(List.of(c)).getFirst();
    }

    private Result handOut(UUID assetId, HandOut in, CustodyAssignment.Kind kind) {
        // the asset first: another organisation's id is 404 whatever is sent
        ledger.reachable(assetId);
        if (in.membershipId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose who receives the asset.", "MEMBER_REQUIRED");
        OffsetDateTime now = AppTime.now();
        OffsetDateTime due = kind == CustodyAssignment.Kind.CHECKOUT ? CustodyRules.dueAt(in.dueAt(), now) : null;
        String note = CustodyRules.note(in.note());
        AssetLedger.AssetRef a = ledger.lock(assetId, in.version());
        ledger.requireFree(List.of(a.id()), AssetHold.Purpose.CUSTODY, null, null);
        CustodyRules.requireAvailable(a.status());
        if (open(a.id()) != null || a.custodianMembershipId() != null) {
            throw new ApiError(HttpStatus.CONFLICT, "Someone already holds this asset: take it back first.", "ASSET_IN_CUSTODY");
        }
        UUID id = JavaUtils.genId();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("custodyId", id.toString());
        data.put("membershipId", in.membershipId().toString());
        if (due != null) data.put("dueAt", due.toString());
        if (note != null) data.put("note", note);
        AssetEventType type = kind == CustodyAssignment.Kind.CHECKOUT ? AssetEventType.CHECKED_OUT : AssetEventType.ASSIGNED;
        UUID event = ledger.apply(a.id(), type, AssetLedger.Change.none().withCustodian(in.membershipId())
                .withStatus(Asset.Status.IN_USE).withCondition(in.condition()), data);

        CustodyAssignment c = new CustodyAssignment();
        c.setId(id);
        c.setOrganisationId(CurrentUser.organisationId());
        c.setAssetId(a.id());
        c.setMembershipId(in.membershipId());
        c.setKind(kind);
        c.setOutAt(now);
        c.setDueAt(due);
        c.setOutEventId(event);
        c.setOutCondition(in.condition() != null ? in.condition() : a.currentCondition());
        c.setOutNote(note);
        c.setOutByMembershipId(CurrentUser.membershipId());
        cs.save(c);
        cs.flush();
        if (in.signatureMediaId() != null) assets.attachMedia(a.id(), event, in.signatureMediaId(), true);
        return new Result(assets.get(a.id()), views(List.of(c)).getFirst());
    }

    private Result takeBack(UUID assetId, TakeBack in, CustodyAssignment.Kind kind) {
        String note = CustodyRules.note(in.note());
        Asset.Status status = CustodyRules.backStatus(in.status());
        AssetLedger.AssetRef a = ledger.lock(assetId, in.version());
        CustodyAssignment c = open(a.id());
        if (c == null && a.custodianMembershipId() == null) {
            throw new ApiError(HttpStatus.CONFLICT, "Nobody holds this asset.", "NOT_IN_CUSTODY");
        }
        if (c != null) CustodyRules.requireKind(c.getKind(), kind);
        ledger.requireFree(List.of(a.id()), AssetHold.Purpose.CUSTODY, null, null);
        Map<String, Object> data = new LinkedHashMap<>();
        if (c != null) data.put("custodyId", c.getId().toString());
        data.put("membershipId", (c != null ? c.getMembershipId() : a.custodianMembershipId()).toString());
        if (note != null) data.put("note", note);
        AssetEventType type = kind == CustodyAssignment.Kind.CHECKOUT ? AssetEventType.CHECKED_IN : AssetEventType.RETURNED;
        UUID event = ledger.apply(a.id(), type, AssetLedger.Change.none().withCustodian(null).withStatus(status)
                .withCondition(in.condition()), data);
        if (in.signatureMediaId() != null) assets.attachMedia(a.id(), event, in.signatureMediaId(), true);
        if (c == null) return new Result(assets.get(a.id()), null);
        c.setReturnedAt(AppTime.now());
        c.setReturnEventId(event);
        c.setReturnCondition(in.condition() != null ? in.condition() : a.currentCondition());
        c.setReturnNote(note);
        c.setReturnedByMembershipId(CurrentUser.membershipId());
        cs.save(c);
        cs.flush();
        return new Result(assets.get(a.id()), views(List.of(c)).getFirst());
    }

    // ---- reading

    /** The asset's custody history, newest first. 404 {@code ASSET_NOT_FOUND}. */
    public List<CustodyView> history(UUID assetId) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        return views(CustodyAssignment.query(cs.getEm()).where(CustodyAssignment._assetId, a.id())
                .andWhereIsNull(CustodyAssignment._deletedAt).orderByDesc(CustodyAssignment._outAt).list());
    }

    /**
     * Open custody records of reachable assets, soonest due first then oldest: of one member, of a kind, or only the
     * overdue check-outs. {@code mine} lists the caller's own (whatever their reach: they hold them).
     */
    public PagedResult<CustodyView> list(Pageable pageable, UUID membershipId, CustodyAssignment.Kind kind, boolean overdue,
                                         boolean mine) {
        return list(pageable, membershipId, kind, overdue, mine, null, null);
    }

    /**
     * As above, of assets of {@code branchId} and the branches below it (the active branch; 404 {@code BRANCH_NOT_FOUND})
     * and of {@code sector} (the active sector; 404 {@code SECTOR_NOT_FOUND}).
     */
    public PagedResult<CustodyView> list(Pageable pageable, UUID membershipId, CustodyAssignment.Kind kind, boolean overdue,
                                         boolean mine, UUID branchId, String sector) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.id FROM custody_assignment c JOIN asset a ON a.id = c.asset_id
                WHERE c.returned_at IS NULL AND c.deleted_at IS NULL AND a.deleted_at IS NULL""");
        Map<String, Object> params = new HashMap<>();
        if (mine) {
            sql.append(" AND c.membership_id = :me");
            params.put("me", CurrentUser.membershipId());
        } else {
            BranchScope scope = access.scope();
            if (!scope.all()) {
                List<UUID> reachable = branches.reachableIds(scope);
                sql.append(" AND a.branch_id IN (:branches)");
                params.put("branches", reachable.isEmpty() ? List.of(new UUID(0, 0)) : reachable);
            }
            var sectors = access.sectorScope();
            if (!sectors.all()) {
                sql.append(" AND a.sector_code IN (:sectors)");
                params.put("sectors", sectors.codes().isEmpty() ? List.of("") : sectors.codes());
            }
            if (membershipId != null) {
                sql.append(" AND c.membership_id = :member");
                params.put("member", membershipId);
            }
        }
        sql.append(subtree.condition(branchId, "a.branch_id", params));
        sql.append(subtree.sectorCondition(sector, "a.sector_code", params));
        if (kind != null) {
            sql.append(" AND c.kind = :kind");
            params.put("kind", kind.name());
        }
        if (overdue) {
            sql.append(" AND c.kind = 'CHECKOUT' AND c.due_at < :now");
            params.put("now", AppTime.now());
        }
        sql.append(" ORDER BY c.due_at ASC NULLS LAST, c.out_at ASC, c.id");
        QueryBuilder<?> q = cs.sql(sql.toString()).params(params);
        PagedResult<UUID> ids = Pagination.nativePage(q, pageable, r -> (UUID) r.get("id"));
        List<CustodyAssignment> rows = ids.pageResult().isEmpty() ? List.of()
                : CustodyAssignment.query(cs.getEm()).whereIn(CustodyAssignment._id, ids.pageResult()).list();
        Map<UUID, CustodyAssignment> byId = new HashMap<>();
        rows.forEach(r -> byId.put(r.getId(), r));
        return Pagination.withContent(ids, views(ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList()));
    }

    // ---- for other modules and the asset form

    /** The open custody record of an asset, or null. */
    CustodyAssignment open(UUID assetId) {
        return CustodyAssignment.query(cs.getEm()).where(CustodyAssignment._assetId, assetId)
                .andWhereIsNull(CustodyAssignment._returnedAt).andWhereIsNull(CustodyAssignment._deletedAt).execute();
    }

    // ---- helpers

    private List<CustodyView> views(List<CustodyAssignment> rows) {
        if (rows.isEmpty()) return List.of();
        Map<UUID, Asset> byAsset = new HashMap<>();
        Asset.query(cs.getEm()).whereIn(Asset._id, rows.stream().map(CustodyAssignment::getAssetId).distinct().toList()).list()
                .forEach(a -> byAsset.put(a.getId(), a));
        OffsetDateTime now = AppTime.now();
        return rows.stream().map(c -> {
            Asset a = byAsset.get(c.getAssetId());
            return new CustodyView(c.getId(), c.getAssetId(), a == null ? null : a.getCode(), a == null ? null : a.getName(),
                    c.getMembershipId(), c.getKind(), c.getOutAt(), c.getDueAt(),
                    CustodyRules.overdue(c.getKind(), c.getDueAt(), c.getReturnedAt(), now), c.getOutCondition(), c.getOutNote(),
                    c.getOutEventId(), c.getAcknowledgedAt(), c.getReturnedAt(), c.getReturnCondition(), c.getReturnNote(),
                    c.getReturnEventId());
        }).toList();
    }
}
