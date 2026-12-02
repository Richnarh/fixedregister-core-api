package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.MemberService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.asset.domain.DamageReport;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * An asset's place within its branch, its condition and its damage.
 * <ul>
 *   <li>A move within the branch is one scan: the new location, MOVED in the ledger. Moving between branches is a
 *       movement (the movement module).</li>
 *   <li>A condition change sets the current condition and, optionally, the status (allowed transitions only):
 *       CONDITION_CHANGED or STATUS_CHANGED.</li>
 *   <li>A damage report needs evidence (at least one file, locked on its DAMAGE_REPORTED event), and is refused as a
 *       likely duplicate when an open report of the same cause is within {@value ConditionRules#DUPLICATE_DAYS} days
 *       (409 {@code DAMAGE_REPORT_DUPLICATE}, the open one in {@code data}) unless {@code confirmDuplicate}. It stays
 *       open until resolved (repaired, claimed, written off or no action): DAMAGE_RESOLVED.</li>
 *   <li>Every step sends the version it read and is refused while a movement, stock-take or exit holds the asset
 *       against it.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ConditionService {
    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final MemberService members;
    private final AssetLedger ledger;
    private final AssetService assets;
    private final BranchSubtree subtree;

    public ConditionService(CrudService cs, AccessService access, BranchService branches, MemberService members, AssetLedger ledger,
                            AssetService assets, BranchSubtree subtree) {
        this.subtree = subtree;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.members = members;
        this.ledger = ledger;
        this.assets = assets;
    }

    public record Move(Long version, UUID locationId, String note) {
    }

    public record ConditionChange(Long version, Asset.Condition condition, Asset.Status status, String note) {
    }

    public record NewDamage(Long version, LocalDate occurredOn, DamageReport.Cause cause, DamageReport.Severity severity,
                            String description, BigDecimal costEstimate, String currency, UUID responsibleMembershipId,
                            String responsibleName, String insuranceReference, Asset.Condition condition, Asset.Status status,
                            List<UUID> mediaIds, Boolean confirmDuplicate) {
    }

    /** {@code version} is the report's. */
    public record Resolve(Long version, DamageReport.Resolution resolution, String note, Asset.Condition condition,
                          Asset.Status status) {
    }

    public record DamageView(UUID id, UUID assetId, String assetCode, String assetName, UUID eventId, LocalDate occurredOn,
                             DamageReport.Cause cause, DamageReport.Severity severity, String description,
                             BigDecimal costEstimate, String currency, UUID responsibleMembershipId, String responsibleName,
                             String insuranceReference, DamageReport.Status status, DamageReport.Resolution resolution,
                             String resolutionNote, OffsetDateTime resolvedAt, UUID resolvedEventId, OffsetDateTime createdAt,
                             String createdBy, long version) {
    }

    // ---- moving within the branch

    /**
     * {@code POST /assets/{id}/move}. 400 {@code LOCATION_REQUIRED}, {@code VERSION_REQUIRED}, {@code NOTE_TOO_LONG},
     * {@code LOCATION_BRANCH_MISMATCH} (another branch's location: that is a movement); 404 {@code ASSET_NOT_FOUND},
     * {@code LOCATION_NOT_FOUND}; 409 {@code VERSION_CONFLICT}, {@code ASSET_HELD}, {@code ASSET_NOT_MOVABLE},
     * {@code LOCATION_CLOSED}. Moving to where it already is changes nothing.
     */
    @Transactional
    public AssetService.AssetView move(UUID assetId, Move in) {
        // the asset first: another organisation's id is 404 whatever is sent
        ledger.reachable(assetId);
        if (in.locationId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose where the asset goes.", "LOCATION_REQUIRED");
        String note = CustodyRules.note(in.note());
        AssetLedger.AssetRef a = ledger.lock(assetId, in.version());
        if (in.locationId().equals(a.locationId())) return assets.get(a.id());
        ConditionRules.requireMovable(a.status());
        ledger.requireFree(List.of(a.id()), AssetHold.Purpose.MOVE, null, null);
        Map<String, Object> data = new LinkedHashMap<>();
        if (note != null) data.put("note", note);
        ledger.apply(a.id(), AssetEventType.MOVED, AssetLedger.Change.none().withPlace(null, in.locationId()), data);
        return assets.get(a.id());
    }

    // ---- condition

    /**
     * {@code POST /assets/{id}/condition}. 400 {@code NOTHING_TO_CHANGE}, {@code STATUS_NOT_ALLOWED},
     * {@code NOTE_TOO_LONG}; 409 {@code VERSION_CONFLICT}, {@code ASSET_AWAY}, {@code STATUS_TRANSITION_NOT_ALLOWED},
     * {@code ASSET_HELD} (a status change while held), {@code ASSET_DISPOSED}.
     */
    @Transactional
    public AssetService.AssetView changeCondition(UUID assetId, ConditionChange in) {
        String note = CustodyRules.note(in.note());
        AssetLedger.AssetRef a = ledger.lock(assetId, in.version());
        Asset.Status status = ConditionRules.status(a.status(), in.status());
        Asset.Condition condition = in.condition() == a.currentCondition() ? null : in.condition();
        if (status == null && condition == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a new condition or status.", "NOTHING_TO_CHANGE");
        }
        if (status != null) ledger.requireFree(List.of(a.id()), AssetHold.Purpose.EDIT, null, null);
        Map<String, Object> data = new LinkedHashMap<>();
        if (note != null) data.put("note", note);
        ledger.apply(a.id(), condition != null ? AssetEventType.CONDITION_CHANGED : AssetEventType.STATUS_CHANGED,
                AssetLedger.Change.none().withCondition(condition).withStatus(status), data);
        return assets.get(a.id());
    }

    // ---- damage

    /**
     * {@code POST /assets/{id}/damage-reports}. 400 {@code CAUSE_REQUIRED}, {@code SEVERITY_REQUIRED},
     * {@code DESCRIPTION_REQUIRED}, {@code EVIDENCE_REQUIRED}, {@code DATE_IN_FUTURE}, {@code COST_INVALID},
     * {@code CURRENCY_INVALID}, {@code TEXT_TOO_LONG}, {@code STATUS_NOT_ALLOWED}; 404 {@code ASSET_NOT_FOUND},
     * {@code NOT_FOUND} (responsible member); 409 {@code VERSION_CONFLICT}, {@code DAMAGE_REPORT_DUPLICATE},
     * {@code ASSET_AWAY}, {@code STATUS_TRANSITION_NOT_ALLOWED}, {@code ASSET_HELD}; then the checks of attaching each
     * file ({@code MEDIA_NOT_FOUND}, {@code MEDIA_ATTACHED}).
     */
    @Transactional
    public DamageView reportDamage(UUID assetId, NewDamage in) {
        ledger.reachable(assetId);
        if (in.cause() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the cause of the damage.", "CAUSE_REQUIRED");
        if (in.severity() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose how bad the damage is.", "SEVERITY_REQUIRED");
        String description = ConditionRules.description(in.description());
        List<UUID> media = in.mediaIds() == null ? List.of() : in.mediaIds().stream().filter(Objects::nonNull).distinct().toList();
        if (media.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Add at least one photo or document of the damage.", "EVIDENCE_REQUIRED");
        }
        LocalDate on = ConditionRules.occurredOn(in.occurredOn(), AppTime.today());
        BigDecimal cost = ConditionRules.cost(in.costEstimate());
        String currency = currency(in.currency());
        String responsibleName = ConditionRules.text(in.responsibleName(), 200, "TEXT_TOO_LONG");
        String insurance = ConditionRules.text(in.insuranceReference(), 100, "TEXT_TOO_LONG");
        UUID responsible = in.responsibleMembershipId() == null ? null : members.get(in.responsibleMembershipId()).id();

        AssetLedger.AssetRef a = ledger.lock(assetId, in.version());
        Asset.Status status = ConditionRules.status(a.status(), in.status());
        Asset.Condition condition = ConditionRules.afterDamage(in.severity(), in.condition(), a.currentCondition());
        if (!Boolean.TRUE.equals(in.confirmDuplicate())) {
            for (DamageReport open : DamageReport.query(cs.getEm()).where(DamageReport._assetId, a.id())
                    .andWhere(DamageReport._status, DamageReport.Status.OPEN).andWhereIsNull(DamageReport._deletedAt).list()) {
                if (ConditionRules.duplicate(in.cause(), on, open.getCause(), open.getOccurredOn())) {
                    throw new ApiError(HttpStatus.CONFLICT, "This damage looks already reported. Send confirmDuplicate to report it again.",
                            "DAMAGE_REPORT_DUPLICATE", Map.of("damageReportId", open.getId()));
                }
            }
        }
        if (status != null) ledger.requireFree(List.of(a.id()), AssetHold.Purpose.EDIT, null, null);

        UUID id = JavaUtils.genId();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("damageReportId", id.toString());
        data.put("cause", in.cause().name());
        data.put("severity", in.severity().name());
        data.put("occurredOn", on.toString());
        UUID event = ledger.apply(a.id(), AssetEventType.DAMAGE_REPORTED,
                AssetLedger.Change.none().withCondition(condition).withStatus(status), data);

        DamageReport r = new DamageReport();
        r.setId(id);
        r.setOrganisationId(CurrentUser.organisationId());
        r.setAssetId(a.id());
        r.setEventId(event);
        r.setOccurredOn(on);
        r.setCause(in.cause());
        r.setSeverity(in.severity());
        r.setDescription(description);
        r.setCostEstimate(cost);
        r.setCurrency(currency != null ? currency : a.currency());
        r.setResponsibleMembershipId(responsible);
        r.setResponsibleName(responsibleName);
        r.setInsuranceReference(insurance);
        cs.save(r);
        cs.flush();
        for (UUID m : media) assets.attachMedia(a.id(), event, m, true);
        return views(List.of(r)).getFirst();
    }

    /**
     * {@code POST /damage-reports/{id}/resolve}. 404 {@code DAMAGE_REPORT_NOT_FOUND} (also on an asset out of reach); 400
     * {@code RESOLUTION_REQUIRED}, {@code VERSION_REQUIRED}, {@code NOTE_TOO_LONG}, {@code STATUS_NOT_ALLOWED}; 409
     * {@code VERSION_CONFLICT}, {@code DAMAGE_REPORT_RESOLVED}, and the status checks of {@link #changeCondition}.
     */
    @Transactional
    public DamageView resolve(UUID reportId, Resolve in) {
        DamageReport r = report(reportId);
        if (in.resolution() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say how the damage was resolved.", "RESOLUTION_REQUIRED");
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (in.version() != r.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This report was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        if (r.getStatus() == DamageReport.Status.RESOLVED) {
            throw new ApiError(HttpStatus.CONFLICT, "This damage is already resolved.", "DAMAGE_REPORT_RESOLVED");
        }
        String note = CustodyRules.note(in.note());
        AssetLedger.AssetRef a = ledger.reachable(r.getAssetId());
        Asset.Status status = ConditionRules.status(a.status(), in.status());
        Asset.Condition condition = in.condition() == a.currentCondition() ? null : in.condition();
        if (status != null) ledger.requireFree(List.of(a.id()), AssetHold.Purpose.EDIT, null, null);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("damageReportId", r.getId().toString());
        data.put("resolution", in.resolution().name());
        if (note != null) data.put("note", note);
        UUID event = ledger.apply(a.id(), AssetEventType.DAMAGE_RESOLVED,
                AssetLedger.Change.none().withCondition(condition).withStatus(status), data);
        r.setStatus(DamageReport.Status.RESOLVED);
        r.setResolution(in.resolution());
        r.setResolutionNote(note);
        r.setResolvedAt(AppTime.now());
        r.setResolvedEventId(event);
        cs.save(r);
        cs.flush();
        return views(List.of(r)).getFirst();
    }

    /** The asset's damage reports, newest first. 404 {@code ASSET_NOT_FOUND}. */
    public List<DamageView> damageReports(UUID assetId) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        return views(DamageReport.query(cs.getEm()).where(DamageReport._assetId, a.id()).andWhereIsNull(DamageReport._deletedAt)
                .orderByDesc(DamageReport._occurredOn).thenByDesc(DamageReport._createdAt).list());
    }

    /** One report. 404 {@code DAMAGE_REPORT_NOT_FOUND}. */
    public DamageView damageReport(UUID id) {
        return views(List.of(report(id))).getFirst();
    }

    /** Damage reports of reachable assets (open ones by default, every one with {@code all}), newest first; by severity. */
    public PagedResult<DamageView> list(Pageable pageable, DamageReport.Status status, boolean all, DamageReport.Severity severity) {
        return list(pageable, status, all, severity, null);
    }

    /** As above, of assets of {@code branchId} and the branches below it (the active branch; 404 {@code BRANCH_NOT_FOUND}). */
    public PagedResult<DamageView> list(Pageable pageable, DamageReport.Status status, boolean all, DamageReport.Severity severity,
                                        UUID branchId) {
        return list(pageable, status, all, severity, branchId, null);
    }

    /** As above, of assets of {@code sector} too (the active sector; 404 {@code SECTOR_NOT_FOUND}). */
    public PagedResult<DamageView> list(Pageable pageable, DamageReport.Status status, boolean all, DamageReport.Severity severity,
                                        UUID branchId, String sector) {
        StringBuilder sql = new StringBuilder("""
                SELECT d.id FROM damage_report d JOIN asset a ON a.id = d.asset_id
                WHERE d.deleted_at IS NULL AND a.deleted_at IS NULL""");
        Map<String, Object> params = new HashMap<>();
        if (!all || status != null) {
            sql.append(" AND d.status = :status");
            params.put("status", (status == null ? DamageReport.Status.OPEN : status).name());
        }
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
        sql.append(subtree.condition(branchId, "a.branch_id", params));
        sql.append(subtree.sectorCondition(sector, "a.sector_code", params));
        if (severity != null) {
            sql.append(" AND d.severity = :severity");
            params.put("severity", severity.name());
        }
        sql.append(" ORDER BY d.occurred_on DESC, d.created_at DESC, d.id");
        QueryBuilder<?> q = cs.sql(sql.toString()).params(params);
        PagedResult<UUID> ids = Pagination.nativePage(q, pageable, r -> (UUID) r.get("id"));
        Map<UUID, DamageReport> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) {
            DamageReport.query(cs.getEm()).whereIn(DamageReport._id, ids.pageResult()).list().forEach(d -> byId.put(d.getId(), d));
        }
        return Pagination.withContent(ids, views(ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList()));
    }

    // ---- helpers

    private DamageReport report(UUID id) {
        DamageReport r = id == null ? null
                : DamageReport.query(cs.getEm()).where(DamageReport._id, id).andWhereIsNull(DamageReport._deletedAt).execute();
        if (r == null) throw new ApiError(HttpStatus.NOT_FOUND, "Damage report not found", "DAMAGE_REPORT_NOT_FOUND");
        try {
            ledger.reachable(r.getAssetId());
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Damage report not found", "DAMAGE_REPORT_NOT_FOUND");
        }
        return r;
    }

    private static String currency(String currency) {
        if (currency == null || currency.isBlank()) return null;
        String c = currency.trim().toUpperCase(Locale.ROOT);
        if (!c.matches("^[A-Z]{3}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "Use a 3-letter currency code.", "CURRENCY_INVALID");
        return c;
    }

    private List<DamageView> views(List<DamageReport> rows) {
        if (rows.isEmpty()) return List.of();
        Map<UUID, Asset> byAsset = new HashMap<>();
        Asset.query(cs.getEm()).whereIn(Asset._id, rows.stream().map(DamageReport::getAssetId).distinct().toList()).list()
                .forEach(a -> byAsset.put(a.getId(), a));
        return rows.stream().map(d -> {
            Asset a = byAsset.get(d.getAssetId());
            return new DamageView(d.getId(), d.getAssetId(), a == null ? null : a.getCode(), a == null ? null : a.getName(),
                    d.getEventId(), d.getOccurredOn(), d.getCause(), d.getSeverity(), d.getDescription(), d.getCostEstimate(),
                    d.getCurrency(), d.getResponsibleMembershipId(), d.getResponsibleName(), d.getInsuranceReference(),
                    d.getStatus(), d.getResolution(), d.getResolutionNote(), d.getResolvedAt(), d.getResolvedEventId(),
                    d.getCreatedAt(), d.getCreatedBy(), d.getVersion());
        }).toList();
    }
}
