package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.application.AssetRules;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.domain.Downtime;
import com.pointregister.maintenance.domain.FaultRequest;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.media.application.MediaService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Fault requests: a fault reported on an asset, in the app or on the public QR page, waiting in its branch's inbox to
 * be triaged.
 * <ul>
 *   <li>Reporting (FAULT_REPORT) records FAULT_REPORTED on the asset; "not usable" starts its downtime at once.</li>
 *   <li>Converting (WORK_ORDER_CREATE) makes a work order of it (the downtime goes with it when the work takes the asset
 *       out of service); merging adds it to an open work order on the same asset; dismissing (with a reason) ends the
 *       downtime the fault started.</li>
 * </ul>
 * A request is seen by whoever reaches its branch and its asset's sector (404 otherwise), as every branch list.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class FaultRequestService {
    static final String MEDIA_TARGET = "fault_request";
    static final int MAX_FILES = 10;

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final OrgCounters counters;
    private final MediaService media;
    private final WorkOrderService workOrders;
    private final MaintenanceNotifications notifications;

    public FaultRequestService(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger, OrgCounters counters,
                               MediaService media, WorkOrderService workOrders, MaintenanceNotifications notifications) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.counters = counters;
        this.media = media;
        this.workOrders = workOrders;
        this.notifications = notifications;
    }

    // ---- requests and views

    /** {@code mediaIds}: the reporter's own uploaded photos or videos, attached to the request. */
    public record NewFault(UUID assetId, String description, Boolean usable, WorkOrder.Priority priority, List<UUID> mediaIds) {
    }

    /** A work order made of the request; left out: corrective, the request's priority, out of service when not usable. */
    public record Convert(Long version, WorkOrder.Type type, WorkOrder.Priority priority, String title, String description,
                          Boolean outOfService, BigDecimal estimatedCost) {
    }

    public record Merge(Long version, UUID workOrderId) {
    }

    public record Dismiss(Long version, String reason) {
    }

    public record FaultView(UUID id, String reference, UUID assetId, String assetCode, String assetName, String sectorCode,
                            UUID branchId, String branchName, FaultRequest.Channel channel, String description, boolean usable,
                            WorkOrder.Priority priority, String reporterName, String reporterPhone, String reportedBy,
                            FaultRequest.Status status, UUID workOrderId, String workOrderNumber, String dismissReason,
                            List<UUID> mediaIds, OffsetDateTime createdAt, long version) {
    }

    public record Filter(FaultRequest.Status status, UUID branchId, String sector, UUID assetId, FaultRequest.Channel channel) {
    }

    // ---- reporting

    /**
     * {@code POST /fault-requests}: a fault on an asset in reach. 400 {@code DESCRIPTION_REQUIRED},
     * {@code USABLE_REQUIRED}, {@code TOO_MANY_FILES}; 404 {@code ASSET_NOT_FOUND}, {@code MEDIA_NOT_FOUND}; 409
     * {@code ASSET_DISPOSED} (off the register).
     */
    @Transactional
    public FaultView create(NewFault in) {
        String description = FaultRules.description(in.description());
        boolean usable = FaultRules.usable(in.usable());
        AssetLedger.AssetRef a = ledger.reachable(in.assetId());
        requireOnRegister(a.status());
        List<UUID> files = in.mediaIds() == null ? List.of() : in.mediaIds().stream().filter(Objects::nonNull).distinct().toList();
        if (files.size() > MAX_FILES) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + MAX_FILES + " files.", "TOO_MANY_FILES");
        FaultRequest f = newRequest(CurrentUser.organisationId(), a, FaultRequest.Channel.APP, description, usable);
        f.setPriority(in.priority());
        f.setReportedByMembershipId(CurrentUser.membershipId());
        cs.save(f);
        cs.flush();
        for (UUID m : files) media.attach(m, MEDIA_TARGET, f.getId(), false);
        reported(f, null);
        return view(f);
    }

    /**
     * A new request on the asset (in the caller's transaction, its organisation bound): numbered FR-2026-00001. Also
     * the public page's.
     */
    FaultRequest newRequest(UUID organisationId, AssetLedger.AssetRef a, FaultRequest.Channel channel, String description, boolean usable) {
        FaultRequest f = new FaultRequest();
        f.setId(JavaUtils.genId());
        f.setOrganisationId(organisationId);
        int year = AppTime.today().getYear();
        f.setReference(FaultRules.reference(year, counters.next(organisationId, "fault_request-" + year)));
        f.setAssetId(a.id());
        f.setBranchId(a.branchId());
        f.setChannel(channel);
        f.setDescription(description);
        f.setUsable(usable);
        f.setStatus(FaultRequest.Status.NEW);
        return f;
    }

    /**
     * A fault a tenant reported from their lease's page (Real Estate pack), on an asset of their unit, in the caller's
     * transaction (the organisation bound, nobody signed in). The asset was checked by the caller. Its reference.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public String fromTenant(UUID organisationId, UUID assetId, String description, boolean usable, String name, String phone, String ipHash,
                             String unit) {
        AssetLedger.AssetRef a = ledger.find(assetId);
        FaultRequest f = newRequest(organisationId, a, FaultRequest.Channel.PUBLIC_QR, description, usable);
        f.setReporterName(name);
        f.setReporterPhone(phone);
        f.setIpHash(ipHash);
        cs.save(f);
        cs.flush();
        reported(f, (name == null ? "a tenant" : name) + " (tenant page, " + unit + ")");
        return f.getReference();
    }

    /** After a request is saved: FAULT_REPORTED on the asset, downtime when not usable, the branch's managers told. */
    void reported(FaultRequest f, String reporter) {
        // the asset's row first: two reports at once on one asset are ordered (one downtime, never a clash)
        cs.sql("SELECT id FROM asset WHERE id = :id FOR UPDATE").param("id", f.getAssetId()).list(r -> r.get(0));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("faultRequestId", f.getId().toString());
        data.put("reference", f.getReference());
        data.put("channel", f.getChannel().name());
        data.put("usable", f.isUsable());
        data.put("description", f.getDescription());
        if (reporter != null) data.put("reporter", reporter);
        ledger.record(f.getAssetId(), AssetEventType.FAULT_REPORTED, data);
        if (!f.isUsable()) {
            workOrders.startDowntime(f.getOrganisationId(), f.getAssetId(), f.getBranchId(), Downtime.Cause.BREAKDOWN, f.getId(),
                    "Reported " + f.getReference());
        }
        notifications.faultReported(f);
    }

    // ---- the inbox

    /** {@code GET /fault-requests}: newest first; a branch narrows to it and those below, a sector to its assets. */
    public PagedResult<FaultView> list(Filter in, Pageable pageable) {
        Filter f = in == null ? new Filter(null, null, null, null, null) : in;
        StringBuilder sql = new StringBuilder("SELECT r.id FROM fault_request r JOIN asset a ON a.id = r.asset_id WHERE r.deleted_at IS NULL");
        Map<String, Object> p = new HashMap<>();
        BranchScope scope = access.scope();
        if (!scope.all()) {
            List<UUID> reach = branches.reachableIds(scope);
            sql.append(" AND r.branch_id IN (:reach)");
            p.put("reach", reach.isEmpty() ? List.of(new UUID(0, 0)) : reach);
        }
        String sector = f.sector() == null || f.sector().isBlank() ? null : f.sector().strip().toUpperCase(Locale.ROOT);
        SectorScope sectors = access.sectorScope();
        if (sector != null) {
            access.requireSector(sector);
            sql.append(" AND a.sector_code = :sector");
            p.put("sector", sector);
        } else if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            sql.append(" AND a.sector_code IN (:sectors)");
            p.put("sectors", codes.isEmpty() ? List.of("") : codes);
        }
        if (f.branchId() != null) {
            sql.append(" AND r.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ CAST(:path AS ltree))");
            p.put("org", CurrentUser.organisationId());
            p.put("path", branches.getReachable(f.branchId()).getPath());
        }
        if (f.status() != null) {
            sql.append(" AND r.status = :status");
            p.put("status", f.status().name());
        }
        if (f.assetId() != null) {
            sql.append(" AND r.asset_id = :asset");
            p.put("asset", f.assetId());
        }
        if (f.channel() != null) {
            sql.append(" AND r.channel = :channel");
            p.put("channel", f.channel().name());
        }
        sql.append(" ORDER BY r.created_at DESC, r.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(p), pageable, r -> (UUID) r.get(0));
        Map<UUID, FaultRequest> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) {
            FaultRequest.query(cs.getEm()).whereIn(FaultRequest._id, ids.pageResult()).list().forEach(r -> byId.put(r.getId(), r));
        }
        return Pagination.withContent(ids, views(ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList()));
    }

    /** {@code GET /fault-requests/{id}}. 404 {@code FAULT_REQUEST_NOT_FOUND}. */
    public FaultView get(UUID id) {
        return view(visible(id));
    }

    /** New requests waiting in the caller's reach (the dashboard's "faults waiting for review"). */
    public long waiting(UUID branchId, String sector) {
        return list(new Filter(FaultRequest.Status.NEW, branchId, sector, null, null), org.springframework.data.domain.PageRequest.of(0, 1))
                .count();
    }

    // ---- triage

    /**
     * {@code POST /fault-requests/{id}/convert}: a work order of the request (corrective unless said otherwise). 409
     * {@code FAULT_REQUEST_DECIDED}, {@code VERSION_CONFLICT}; the work order's own errors.
     */
    @Transactional
    public FaultView convert(UUID id, Convert in) {
        FaultRequest f = writable(id, in == null ? null : in.version());
        requireNew(f);
        WorkOrder.Priority priority = in.priority() != null ? in.priority() : f.getPriority() != null ? f.getPriority() : WorkOrder.Priority.NORMAL;
        String title = in.title() != null && !in.title().isBlank() ? in.title() : titleOf(f.getDescription());
        String description = in.description() != null ? in.description() : f.getDescription();
        boolean outOfService = in.outOfService() != null ? in.outOfService() : !f.isUsable();
        WorkOrder w = workOrders.createFromFault(f.getId(), f.getAssetId(), in.type(), priority, title, description, outOfService,
                in.estimatedCost());
        f.setStatus(FaultRequest.Status.CONVERTED);
        f.setWorkOrderId(w.getId());
        cs.save(f);
        cs.flush();
        // the fault's downtime ends unless the work took it over (the asset out of service)
        if (!outOfService) endDowntime(f, "Converted to " + w.getNumber() + " (still in use)");
        return view(f);
    }

    /**
     * {@code POST /fault-requests/{id}/merge}: the request joins an open work order on the same asset. 400
     * {@code WORK_ORDER_OTHER_ASSET}; 404 {@code WORK_ORDER_NOT_FOUND}; 409 {@code FAULT_REQUEST_DECIDED},
     * {@code WORK_ORDER_WRONG_STATUS}, {@code VERSION_CONFLICT}.
     */
    @Transactional
    public FaultView merge(UUID id, Merge in) {
        FaultRequest f = writable(id, in == null ? null : in.version());
        requireNew(f);
        if (in.workOrderId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the work order.", "WORK_ORDER_REQUIRED");
        WorkOrder w = workOrders.requireOpen(in.workOrderId());
        if (!w.getAssetId().equals(f.getAssetId())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "That work order is for another asset.", "WORK_ORDER_OTHER_ASSET");
        }
        f.setStatus(FaultRequest.Status.MERGED);
        f.setWorkOrderId(w.getId());
        cs.save(f);
        cs.flush();
        workOrders.step(w, "FAULT_MERGED", w.getStatus(), w.getStatus(), f.getDescription().length() > 500
                ? f.getDescription().substring(0, 500) : f.getDescription(), Map.of("faultRequestId", f.getId().toString(),
                "reference", f.getReference()));
        // a work order already keeping the asset out of service has its own downtime; otherwise the fault's ends here
        if (!w.isOutOfService()) endDowntime(f, "Merged into " + w.getNumber());
        return view(f);
    }

    /** {@code POST /fault-requests/{id}/dismiss}: with a reason (400 {@code REASON_REQUIRED}); its downtime ends. */
    @Transactional
    public FaultView dismiss(UUID id, Dismiss in) {
        FaultRequest f = writable(id, in == null ? null : in.version());
        requireNew(f);
        String reason = MaintenanceRules.note(in.reason(), 1000);
        if (reason == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the report is dismissed.", "REASON_REQUIRED");
        f.setStatus(FaultRequest.Status.DISMISSED);
        f.setDismissReason(reason);
        cs.save(f);
        cs.flush();
        endDowntime(f, "Dismissed: " + reason);
        return view(f);
    }

    // ---- helpers

    /** The request, if the caller reaches its branch and its asset's sector; 404 {@code FAULT_REQUEST_NOT_FOUND}. */
    public FaultRequest visible(UUID id) {
        FaultRequest f = id == null ? null : FaultRequest.query(cs.getEm()).where(FaultRequest._id, id).andWhereIsNull(FaultRequest._deletedAt).execute();
        if (f == null) throw notFound();
        try {
            branches.getReachable(f.getBranchId());
            AssetLedger.AssetRef a = ledger.find(f.getAssetId());
            if (!access.sectorScope().reaches(a.sectorCode())) throw notFound();
        } catch (ApiError e) {
            throw notFound();
        }
        return f;
    }

    private FaultRequest writable(UUID id, Long version) {
        FaultRequest f = visible(id);
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(f, LockModeType.PESSIMISTIC_WRITE);
        if (version != f.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This report was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        return f;
    }

    private static void requireNew(FaultRequest f) {
        if (f.getStatus() != FaultRequest.Status.NEW) {
            throw new ApiError(HttpStatus.CONFLICT, "This report was already " + f.getStatus().name().toLowerCase(Locale.ROOT) + ".",
                    "FAULT_REQUEST_DECIDED");
        }
    }

    /**
     * Ends the downtime this request started, if it is still open and no work order has taken it over; when another
     * new request still says the asset cannot be used, the downtime stays open and goes to that one.
     */
    private void endDowntime(FaultRequest f, String why) {
        Downtime d = Downtime.query(cs.getEm()).where(Downtime._faultRequestId, f.getId()).andWhereIsNull(Downtime._endedAt)
                .andWhereIsNull(Downtime._workOrderId).andWhereIsNull(Downtime._deletedAt).execute();
        if (d == null) return;
        cs.getEm().lock(d, LockModeType.PESSIMISTIC_WRITE);
        FaultRequest other = FaultRequest.query(cs.getEm()).where(FaultRequest._assetId, f.getAssetId())
                .andWhere(FaultRequest._status, FaultRequest.Status.NEW).andWhere(FaultRequest._usable, false)
                .andWhereIsNull(FaultRequest._deletedAt).list().stream().filter(x -> !x.getId().equals(f.getId())).findFirst().orElse(null);
        if (other != null) {
            d.setFaultRequestId(other.getId());
            cs.save(d);
            cs.flush();
            return;
        }
        OffsetDateTime now = AppTime.now();
        d.setEndedAt(now);
        d.setHours(MaintenanceRules.hours(d.getStartedAt(), now));
        cs.save(d);
        cs.flush();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("faultRequestId", f.getId().toString());
        data.put("hours", d.getHours());
        data.put("note", why);
        ledger.record(f.getAssetId(), AssetEventType.DOWNTIME_ENDED, data);
    }

    static void requireOnRegister(com.pointregister.asset.domain.Asset.Status status) {
        if (AssetRules.gone(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset has left the organisation.", "ASSET_DISPOSED");
        }
    }

    /** A work order's title from the report: its first line, at most 120 characters. */
    static String titleOf(String description) {
        String first = description == null ? "Fault" : description.strip().split("\\R", 2)[0];
        if (first.isBlank()) first = "Fault";
        return first.length() > 120 ? first.substring(0, 117) + "..." : first;
    }

    static ApiError notFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "Fault report not found", "FAULT_REQUEST_NOT_FOUND");
    }

    private FaultView view(FaultRequest f) {
        return views(List.of(f)).getFirst();
    }

    private List<FaultView> views(List<FaultRequest> list) {
        if (list.isEmpty()) return List.of();
        Set<UUID> assetIds = new HashSet<>();
        Set<UUID> branchIds = new HashSet<>();
        Set<UUID> workOrderIds = new HashSet<>();
        Set<UUID> members = new HashSet<>();
        list.forEach(f -> {
            assetIds.add(f.getAssetId());
            branchIds.add(f.getBranchId());
            if (f.getWorkOrderId() != null) workOrderIds.add(f.getWorkOrderId());
            if (f.getReportedByMembershipId() != null) members.add(f.getReportedByMembershipId());
        });
        Map<UUID, String[]> assets = new HashMap<>();
        cs.sql("SELECT id, code, name, sector_code FROM asset WHERE id IN (:ids)").param("ids", List.copyOf(assetIds))
                .list(r -> assets.put((UUID) r.get(0), new String[]{r.getString(1), r.getString(2), r.getString(3)}));
        Map<UUID, String> branchNames = new HashMap<>();
        cs.sql("SELECT id, name FROM branch WHERE id IN (:ids)").param("ids", List.copyOf(branchIds))
                .list(r -> branchNames.put((UUID) r.get(0), r.getString(1)));
        Map<UUID, String> numbers = new HashMap<>();
        if (!workOrderIds.isEmpty()) {
            cs.sql("SELECT id, number FROM work_order WHERE id IN (:ids)").param("ids", List.copyOf(workOrderIds))
                    .list(r -> numbers.put((UUID) r.get(0), r.getString(1)));
        }
        Map<UUID, String> names = access.memberNames(members);
        Map<UUID, List<UUID>> files = new HashMap<>();
        cs.sql("SELECT target_id, id FROM media WHERE target_type = :type AND target_id IN (:ids) AND deleted_at IS NULL ORDER BY created_at")
                .param("type", MEDIA_TARGET).param("ids", list.stream().map(FaultRequest::getId).toList())
                .list(r -> files.computeIfAbsent((UUID) r.get(0), k -> new ArrayList<>()).add((UUID) r.get(1)));
        return list.stream().map(f -> {
            String[] a = assets.getOrDefault(f.getAssetId(), new String[3]);
            return new FaultView(f.getId(), f.getReference(), f.getAssetId(), a[0], a[1], a[2], f.getBranchId(),
                    branchNames.get(f.getBranchId()), f.getChannel(), f.getDescription(), f.isUsable(), f.getPriority(),
                    f.getReporterName(), f.getReporterPhone(), names.get(f.getReportedByMembershipId()), f.getStatus(),
                    f.getWorkOrderId(), numbers.get(f.getWorkOrderId()), f.getDismissReason(), files.getOrDefault(f.getId(), List.of()),
                    f.getCreatedAt(), f.getVersion());
        }).toList();
    }
}
