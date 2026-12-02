package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.approval.application.ApprovalRules;
import com.pointregister.approval.application.ApprovalService;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.asset.domain.AssetExit;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Asset exits (basic): sold, donated, scrapped, destroyed, lost, stolen or returned to the lessor.
 * <ul>
 *   <li>A request needs a reason and evidence (at least one file, locked on its EXIT_REQUESTED event). The asset must
 *       be on site or missing (a missing one only as lost or stolen), held by nobody (returned first) and free of
 *       movements and stock-takes.</li>
 *   <li>It goes through the approval rules (subject EXIT, kind the exit type, value the asset's book value, for now its
 *       cost). With no rule applying, or once every step is approved, it completes: the asset is DISPOSED (final) and
 *       its code retired, so it is never given out again.</li>
 *   <li>While pending, the exit holds the asset: nothing moves, changes hands or is adjusted.</li>
 *   <li>A rejection or a cancellation ends the request (EXIT_REJECTED, EXIT_CANCELLED); the asset stays as it was.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ExitService {
    static final String COUNTER = "asset_exit_number";
    static final String HOLD_KIND = "EXIT";

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final AssetService assets;
    private final ApprovalService approvals;
    private final OrgCounters counters;
    private final BranchSubtree subtree;
    private final List<AssetLeaving> leaving;

    public ExitService(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger, AssetService assets,
                       ApprovalService approvals, OrgCounters counters, BranchSubtree subtree, List<AssetLeaving> leaving) {
        this.subtree = subtree;
        this.leaving = leaving;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.assets = assets;
        this.approvals = approvals;
        this.counters = counters;
    }

    public record NewExit(UUID assetId, Long version, AssetExit.Type type, String reason, LocalDate exitDate,
                          BigDecimal proceeds, String currency, String counterparty, String reference, List<UUID> mediaIds) {
    }

    public record Decision(Boolean approve, String note) {
    }

    public record Cancel(String note) {
    }

    public record ExitView(UUID id, String number, UUID assetId, String assetCode, String assetName, AssetExit.Type type,
                           AssetExit.Status status, String reason, LocalDate exitDate, BigDecimal proceeds, String currency,
                           String counterparty, String reference, BigDecimal bookValue, UUID requestedByMembershipId,
                           UUID requestEventId, OffsetDateTime decidedAt, String decisionNote, UUID disposedEventId,
                           OffsetDateTime createdAt, String createdBy, long version, ApprovalService.State approval) {
    }

    // ---- writing

    /**
     * {@code POST /asset-exits}. 400 {@code ASSET_REQUIRED}, {@code TYPE_REQUIRED}, {@code REASON_REQUIRED},
     * {@code EVIDENCE_REQUIRED}, {@code DATE_TOO_FAR}, {@code PROCEEDS_NOT_ALLOWED}, {@code COST_INVALID},
     * {@code CURRENCY_INVALID}, {@code TEXT_TOO_LONG}, {@code VERSION_REQUIRED}; 404 {@code ASSET_NOT_FOUND}; 409
     * {@code VERSION_CONFLICT}, {@code ASSET_DISPOSED}, {@code ASSET_AWAY}, {@code EXIT_TYPE_NOT_ALLOWED},
     * {@code ASSET_IN_CUSTODY}, {@code ASSET_HELD} (an open movement, stock-take or another exit); then the checks of
     * attaching each file.
     */
    @Transactional
    public ExitView request(NewExit in) {
        if (in.assetId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the asset.", "ASSET_REQUIRED");
        if (in.type() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose how the asset leaves.", "TYPE_REQUIRED");
        String reason = ExitRules.reason(in.reason());
        List<UUID> media = in.mediaIds() == null ? List.of() : in.mediaIds().stream().filter(Objects::nonNull).distinct().toList();
        if (media.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Add at least one document or photo as evidence.", "EVIDENCE_REQUIRED");
        }
        LocalDate date = ExitRules.exitDate(in.exitDate(), AppTime.today());
        BigDecimal proceeds = ExitRules.proceeds(in.proceeds(), in.type());
        String currency = currency(in.currency());
        String counterparty = ConditionRules.text(in.counterparty(), 200, "TEXT_TOO_LONG");
        String reference = ConditionRules.text(in.reference(), 100, "TEXT_TOO_LONG");

        AssetLedger.AssetRef a = ledger.lock(in.assetId(), in.version());
        ExitRules.requireExitable(a.status(), in.type());
        ledger.requireFree(List.of(a.id()), AssetHold.Purpose.DISPOSE, null, null);
        if (a.custodianMembershipId() != null || CustodyAssignment.query(cs.getEm()).where(CustodyAssignment._assetId, a.id())
                .andWhereIsNull(CustodyAssignment._returnedAt).andWhereIsNull(CustodyAssignment._deletedAt).count() > 0) {
            throw new ApiError(HttpStatus.CONFLICT, "Someone holds this asset: take it back first.", "ASSET_IN_CUSTODY");
        }

        UUID id = JavaUtils.genId();
        String number = ExitRules.number(AppTime.today().getYear(), counters.next(CurrentUser.organisationId(), COUNTER));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exitId", id.toString());
        data.put("number", number);
        data.put("type", in.type().name());
        data.put("exitDate", date.toString());
        UUID event = ledger.record(a.id(), AssetEventType.EXIT_REQUESTED, data);

        AssetExit e = new AssetExit();
        e.setId(id);
        e.setOrganisationId(CurrentUser.organisationId());
        e.setNumber(number);
        e.setAssetId(a.id());
        e.setExitType(in.type());
        e.setReason(reason);
        e.setExitDate(date);
        e.setProceeds(proceeds);
        e.setCurrency(currency != null ? currency : a.currency());
        e.setCounterparty(counterparty);
        e.setReference(reference);
        e.setBookValue(a.acquisitionCost());
        e.setRequestedByMembershipId(CurrentUser.membershipId());
        e.setRequestEventId(event);
        cs.save(e);
        cs.flush();
        for (UUID m : media) assets.attachMedia(a.id(), event, m, true);

        ApprovalService.State state = approvals.open(ApprovalRule.Subject.EXIT, id, in.type().name(), a.acquisitionCost());
        if (state.outcome() == ApprovalRules.Outcome.APPROVED) complete(e, null);
        return view(e);
    }

    /**
     * {@code POST /asset-exits/{id}/approve} with {@code approve} true or false. 404 {@code EXIT_NOT_FOUND}; 409
     * {@code EXIT_CLOSED}; then the approval's checks ({@code SELF_APPROVAL}, {@code APPROVER_ROLE_REQUIRED},
     * {@code NOTE_REQUIRED} on a rejection ...). The last approval completes the exit.
     */
    @Transactional
    public ExitView decide(UUID id, Decision in) {
        // the exit first: another organisation's id is 404 whatever is sent
        AssetExit e = exit(id);
        if (in.approve() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Approve or reject.", "DECISION_REQUIRED");
        requirePending(e);
        AssetLedger.AssetRef asset = ledger.find(e.getAssetId());
        ApprovalService.State state = approvals.decide(ApprovalRule.Subject.EXIT, e.getId(), in.approve(), in.note(),
                List.of(asset.branchId()), List.of(asset.sectorCode()));
        if (state.outcome() == ApprovalRules.Outcome.APPROVED) {
            complete(e, ApprovalRules.note(in.note()));
        } else if (state.outcome() == ApprovalRules.Outcome.REJECTED) {
            e.setStatus(AssetExit.Status.REJECTED);
            e.setDecidedAt(AppTime.now());
            e.setDecisionNote(ApprovalRules.note(in.note()));
            cs.save(e);
            cs.flush();
            ledger.record(e.getAssetId(), AssetEventType.EXIT_REJECTED, Map.of("exitId", e.getId().toString(), "number", e.getNumber()));
        }
        return view(e);
    }

    /**
     * {@code POST /asset-exits/{id}/cancel}: the requester, or someone who may approve exits, withdraws a pending exit.
     * 404 {@code EXIT_NOT_FOUND}; 403 {@code NOT_YOUR_REQUEST}; 409 {@code EXIT_CLOSED}.
     */
    @Transactional
    public ExitView cancel(UUID id, Cancel in) {
        AssetExit e = exit(id);
        requirePending(e);
        if (!e.getRequestedByMembershipId().equals(CurrentUser.membershipId()) && !access.can("EXIT_APPROVE")) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Only the requester or an approver can cancel this exit.", "NOT_YOUR_REQUEST");
        }
        String note = ApprovalRules.note(in == null ? null : in.note());
        approvals.cancel(ApprovalRule.Subject.EXIT, e.getId());
        e.setStatus(AssetExit.Status.CANCELLED);
        e.setDecidedAt(AppTime.now());
        e.setDecisionNote(note);
        cs.save(e);
        cs.flush();
        ledger.record(e.getAssetId(), AssetEventType.EXIT_CANCELLED, Map.of("exitId", e.getId().toString(), "number", e.getNumber()));
        return view(e);
    }

    private void complete(AssetExit e, String note) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exitId", e.getId().toString());
        data.put("number", e.getNumber());
        data.put("type", e.getExitType().name());
        data.put("exitDate", e.getExitDate().toString());
        if (e.getProceeds() != null) data.put("proceeds", e.getProceeds());
        // the books close as an executed disposal (Phase 7) before the asset leaves
        for (AssetLeaving l : leaving) {
            l.leaving(new AssetLeaving.Leaving(e.getOrganisationId(), e.getAssetId(), e.getExitDate(), e.getProceeds(), e.getCurrency(),
                    AssetLeaving.Source.EXIT, e.getId(), e.getNumber(), e.getExitType().name(), e.getReason(), e.getCounterparty()));
        }
        UUID event = ledger.apply(e.getAssetId(), AssetEventType.DISPOSED, AssetLedger.Change.none().withStatus(Asset.Status.DISPOSED), data);
        e.setStatus(AssetExit.Status.COMPLETED);
        e.setDecidedAt(AppTime.now());
        if (note != null) e.setDecisionNote(note);
        e.setDisposedEventId(event);
        cs.save(e);
        cs.flush();
    }

    // ---- reading

    /** One exit with its approval steps. 404 {@code EXIT_NOT_FOUND} (also when its asset is out of reach). */
    public ExitView get(UUID id) {
        return view(exit(id));
    }

    /** Exits of reachable assets, newest first; by status and type. */
    public PagedResult<ExitView> list(Pageable pageable, AssetExit.Status status, AssetExit.Type type) {
        return list(pageable, status, type, null);
    }

    /** As above, of assets of {@code branchId} and the branches below it (the active branch; 404 {@code BRANCH_NOT_FOUND}). */
    public PagedResult<ExitView> list(Pageable pageable, AssetExit.Status status, AssetExit.Type type, UUID branchId) {
        return list(pageable, status, type, branchId, null);
    }

    /** As above, of assets of {@code sector} too (the active sector; 404 {@code SECTOR_NOT_FOUND}). */
    public PagedResult<ExitView> list(Pageable pageable, AssetExit.Status status, AssetExit.Type type, UUID branchId, String sector) {
        StringBuilder sql = new StringBuilder("""
                SELECT e.id FROM asset_exit e JOIN asset a ON a.id = e.asset_id WHERE e.deleted_at IS NULL""");
        Map<String, Object> params = new HashMap<>();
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
        if (status != null) {
            sql.append(" AND e.status = :status");
            params.put("status", status.name());
        }
        sql.append(subtree.condition(branchId, "a.branch_id", params));
        sql.append(subtree.sectorCondition(sector, "a.sector_code", params));
        if (type != null) {
            sql.append(" AND e.exit_type = :type");
            params.put("type", type.name());
        }
        sql.append(" ORDER BY e.created_at DESC, e.id");
        QueryBuilder<?> q = cs.sql(sql.toString()).params(params);
        PagedResult<UUID> ids = Pagination.nativePage(q, pageable, r -> (UUID) r.get("id"));
        Map<UUID, AssetExit> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) {
            AssetExit.query(cs.getEm()).whereIn(AssetExit._id, ids.pageResult()).list().forEach(x -> byId.put(x.getId(), x));
        }
        return Pagination.withContent(ids, ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).map(this::view).toList());
    }

    // ---- helpers

    private AssetExit exit(UUID id) {
        AssetExit e = id == null ? null : AssetExit.query(cs.getEm()).where(AssetExit._id, id).andWhereIsNull(AssetExit._deletedAt).execute();
        if (e == null) throw notFound();
        try {
            ledger.reachable(e.getAssetId());
        } catch (ApiError err) {
            throw notFound();
        }
        return e;
    }

    private static void requirePending(AssetExit e) {
        if (e.getStatus() != AssetExit.Status.PENDING_APPROVAL) {
            throw new ApiError(HttpStatus.CONFLICT, "This exit is already " + e.getStatus().name().toLowerCase(Locale.ROOT) + ".",
                    "EXIT_CLOSED");
        }
    }

    private static ApiError notFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "Exit not found", "EXIT_NOT_FOUND");
    }

    private static String currency(String currency) {
        if (currency == null || currency.isBlank()) return null;
        String c = currency.trim().toUpperCase(Locale.ROOT);
        if (!c.matches("^[A-Z]{3}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "Use a 3-letter currency code.", "CURRENCY_INVALID");
        return c;
    }

    private ExitView view(AssetExit e) {
        Asset a = cs.findById(Asset.class, e.getAssetId()).orElse(null);
        return new ExitView(e.getId(), e.getNumber(), e.getAssetId(), a == null ? null : a.getCode(), a == null ? null : a.getName(),
                e.getExitType(), e.getStatus(), e.getReason(), e.getExitDate(), e.getProceeds(), e.getCurrency(), e.getCounterparty(),
                e.getReference(), e.getBookValue(), e.getRequestedByMembershipId(), e.getRequestEventId(), e.getDecidedAt(),
                e.getDecisionNote(), e.getDisposedEventId(), e.getCreatedAt(), e.getCreatedBy(), e.getVersion(),
                approvals.state(ApprovalRule.Subject.EXIT, e.getId()));
    }

    /** A pending exit holds its asset against everything else. */
    @Component
    static class Hold implements AssetHold {
        private final CrudService cs;

        Hold(CrudService cs) {
            this.cs = cs;
        }

        @Override
        public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
            if (assetIds.isEmpty()) return List.of();
            return AssetExit.query(cs.getEm()).whereIn(AssetExit._assetId, assetIds)
                    .andWhere(AssetExit._status, AssetExit.Status.PENDING_APPROVAL).andWhereIsNull(AssetExit._deletedAt).list().stream()
                    .map(e -> new Held(e.getAssetId(), HOLD_KIND, e.getId(), e.getNumber())).toList();
        }
    }
}
