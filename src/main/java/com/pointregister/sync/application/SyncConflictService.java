package com.pointregister.sync.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.config.Auditor;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.factory.Row;
import com.pointregister.records.PagedResult;
import com.pointregister.sync.domain.SyncAction;
import com.pointregister.sync.domain.SyncConflict;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The conflict review (web): offline edits that clashed with the server, side by side with the asset's value now.
 * Each is settled by keeping the server's value, taking the device's, or entering a merged one; settling writes a
 * {@code SYNC_CONFLICT_RESOLVED} event to the asset's ledger (and the edit's own {@code UPDATED} event when the value
 * changes). Only conflicts of assets in reach (branch and sector) are seen; others answer 404. Also: the actions held
 * for review (a typed code already in use).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class SyncConflictService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;
    private final AccessService access;
    private final AssetService assets;
    private final AssetLedger ledger;

    public SyncConflictService(CrudService cs, AccessService access, AssetService assets, AssetLedger ledger) {
        this.cs = cs;
        this.access = access;
        this.assets = assets;
        this.ledger = ledger;
    }

    public enum Resolution { KEEP_SERVER, KEEP_DEVICE, MERGE }

    /** {@code version}: the conflict's; {@code value}: the merged value (MERGE only; null clears the field). */
    public record Resolve(Long version, Resolution resolution, JsonNode value) {
    }

    public record ConflictView(UUID id, UUID assetId, String assetCode, String assetName, String sectorCode, UUID branchId,
                               UUID deviceId, String deviceName, UUID membershipId, String memberName, String field,
                               JsonNode serverValue, JsonNode deviceValue, JsonNode currentValue, long baseVersion,
                               SyncConflict.Status status, JsonNode resolvedValue, String resolvedBy, OffsetDateTime resolvedAt,
                               OffsetDateTime createdAt, long version) {
    }

    public record HeldView(UUID id, UUID deviceId, UUID membershipId, String memberName, String actionType, UUID entityId,
                           OffsetDateTime occurredAt, String errorCode, String message, JsonNode payload, OffsetDateTime createdAt) {
    }

    /**
     * Conflicts, oldest first ({@code status} default OPEN; {@code assetId}; {@code branchId}: that branch and those
     * below it; {@code sector}): as the switchers narrow every list.
     */
    public PagedResult<ConflictView> list(Pageable pageable, SyncConflict.Status status, UUID assetId, UUID branchId, String sector) {
        return list(pageable, status, assetId, branchId, sector, null);
    }

    private PagedResult<ConflictView> list(Pageable pageable, SyncConflict.Status status, UUID assetId, UUID branchId, String sector,
                                           UUID conflictId) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.asset_id, a.code, a.name, a.sector_code, a.branch_id, c.device_id, d.name AS device_name,
                       c.membership_id, c.field, CAST(c.server_value AS text) AS server_value,
                       CAST(c.device_value AS text) AS device_value, c.base_version, c.status, CAST(c.resolved_value AS text) AS resolved_value,
                       c.resolved_by, c.resolved_at, c.created_at, c.version
                FROM sync_conflict c JOIN asset a ON a.id = c.asset_id JOIN device d ON d.id = c.device_id
                WHERE c.organisation_id = :org AND c.deleted_at IS NULL AND a.deleted_at IS NULL""");
        Map<String, Object> params = new HashMap<>();
        params.put("org", CurrentUser.organisationId());
        if (conflictId != null) {
            sql.append(" AND c.id = :conflict");
            params.put("conflict", conflictId);
        } else {
            sql.append(" AND c.status = :status");
            params.put("status", (status == null ? SyncConflict.Status.OPEN : status).name());
        }
        BranchScope scope = access.scope();
        if (!scope.all()) {
            sql.append(" AND a.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ ANY(CAST(:paths AS ltree[])))");
            params.put("paths", scope.sqlArray());
        }
        SectorScope sectors = access.sectorScope();
        if (!sectors.all()) {
            sql.append(" AND a.sector_code IN (:sectors)");
            params.put("sectors", sectors.codes().isEmpty() ? List.of("") : List.copyOf(sectors.codes()));
        }
        if (sector != null && !sector.isBlank()) {
            access.requireSector(sector.strip().toUpperCase(Locale.ROOT));
            sql.append(" AND a.sector_code = :sector");
            params.put("sector", sector.strip().toUpperCase(Locale.ROOT));
        }
        if (assetId != null) {
            sql.append(" AND c.asset_id = :asset");
            params.put("asset", assetId);
        }
        if (branchId != null) {
            String path = cs.sql("SELECT CAST(path AS text) FROM branch WHERE id = :id").param("id", branchId).scalar(String.class);
            if (path == null || !scope.reaches(path)) throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
            sql.append(" AND a.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ CAST(:branchPath AS ltree))");
            params.put("branchPath", path);
        }
        sql.append(" ORDER BY c.created_at, c.id");
        QueryBuilder<Row> query = cs.sql(sql.toString()).params(params);
        PagedResult<Row> page = Pagination.nativePage(query, pageable, r -> r);
        Set<UUID> members = new HashSet<>();
        Set<UUID> assetIds = new HashSet<>();
        page.pageResult().forEach(r -> {
            members.add((UUID) r.get("membership_id"));
            assetIds.add((UUID) r.get("asset_id"));
        });
        Map<UUID, String> names = members.isEmpty() ? Map.of() : access.memberNames(members);
        Map<UUID, Map<String, Object>> current = new HashMap<>();
        for (UUID id : assetIds) current.put(id, assets.values(id).values());
        return Pagination.withContent(page, page.pageResult().stream().map(r -> view(r, names, current)).toList());
    }

    public ConflictView get(UUID id) {
        SyncConflict c = conflict(id);
        return list(Pagination.pageRequest(0, 1, 1), null, null, null, null, c.getId()).pageResult().stream().findFirst()
                .orElseThrow(SyncConflictService::notFound);
    }

    /**
     * Settles an open conflict. 404 {@code CONFLICT_NOT_FOUND}; 400 {@code VERSION_REQUIRED}, {@code RESOLUTION_REQUIRED};
     * 409 {@code VERSION_CONFLICT}, {@code CONFLICT_RESOLVED}; and what the asset's edit answers (a value the field
     * does not accept, a held asset ...).
     */
    @Transactional
    public ConflictView resolve(UUID id, Resolve in) {
        SyncConflict c = conflict(id);
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (in.version() != c.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This conflict was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        if (c.getStatus() != SyncConflict.Status.OPEN) {
            throw new ApiError(HttpStatus.CONFLICT, "This conflict is already settled.", "CONFLICT_RESOLVED");
        }
        if (in.resolution() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose KEEP_SERVER, KEEP_DEVICE or MERGE.", "RESOLUTION_REQUIRED");
        }
        AssetService.Values now = assets.values(c.getAssetId());
        JsonNode value = switch (in.resolution()) {
            case KEEP_SERVER -> JSON.valueToTree(now.values().get(c.getField()));
            case KEEP_DEVICE -> JSON.readTree(c.getDeviceValue() == null ? "null" : c.getDeviceValue());
            case MERGE -> in.value() == null ? JSON.nullNode() : in.value();
        };
        if (in.resolution() != Resolution.KEEP_SERVER && !SyncPushService.same(JSON.valueToTree(now.values().get(c.getField())), value)) {
            Map<String, JsonNode> fields = new LinkedHashMap<>();
            fields.put(c.getField(), value);
            ObjectNode change = SyncRules.change(fields, now.version(), attributes(now.values()));
            assets.update(c.getAssetId(), JSON.treeToValue(change, AssetService.AssetChange.class));
        }
        c.setStatus(switch (in.resolution()) {
            case KEEP_SERVER -> SyncConflict.Status.KEPT_SERVER;
            case KEEP_DEVICE -> SyncConflict.Status.KEPT_DEVICE;
            case MERGE -> SyncConflict.Status.MERGED;
        });
        c.setResolvedValue(JSON.writeValueAsString(value));
        c.setResolvedBy(Auditor.current());
        c.setResolvedAt(AppTime.now());
        cs.save(c);
        cs.flush();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("conflictId", c.getId().toString());
        data.put("field", c.getField());
        data.put("resolution", c.getStatus().name());
        data.put("value", value);
        data.put("deviceId", c.getDeviceId().toString());
        ledger.record(c.getAssetId(), AssetEventType.SYNC_CONFLICT_RESOLVED, data);
        // the last open conflict settled: the asset no longer waits for review (counted under the asset's row lock)
        assets.flagForSyncReview(c.getAssetId(), () -> SyncConflict.query(cs.getEm()).where(SyncConflict._assetId, c.getAssetId())
                .andWhere(SyncConflict._status, SyncConflict.Status.OPEN).andWhereIsNull(SyncConflict._deletedAt).count() > 0);
        return get(c.getId());
    }

    /**
     * Actions rejected and held for review: the member's own devices'; every member's with {@code DEVICE_MANAGE} and
     * reach over every branch and sector (what was sent may be of any branch or sector).
     */
    public PagedResult<HeldView> held(Pageable pageable) {
        boolean all = access.can("DEVICE_MANAGE") && access.scope().all() && access.sectorScope().all();
        Pagination<SyncAction> pagination = new Pagination<>(SyncAction.class, cs);
        PagedResult<SyncAction> page = pagination.page(pageable, qb -> {
            qb.where(SyncAction._held, true).andWhereIsNull(SyncAction._deletedAt);
            if (!all) qb.andWhere(SyncAction._membershipId, CurrentUser.membershipId());
            if (!pageable.getSort().isSorted()) qb.orderByDesc(SyncAction._createdAt).thenByAsc(SyncAction._id);
        });
        Set<UUID> members = new HashSet<>();
        page.pageResult().forEach(a -> members.add(a.getMembershipId()));
        Map<UUID, String> names = members.isEmpty() ? Map.of() : access.memberNames(members);
        return pagination.map(page, a -> new HeldView(a.getId(), a.getDeviceId(), a.getMembershipId(), names.get(a.getMembershipId()),
                a.getActionType(), a.getEntityId(), a.getOccurredAt(), a.getErrorCode(), a.getMessage(),
                a.getPayload() == null ? null : JSON.readTree(a.getPayload()), a.getCreatedAt()));
    }

    // ---- helpers

    /** The conflict, when its asset is in reach (404 {@code CONFLICT_NOT_FOUND} otherwise, never 403). */
    private SyncConflict conflict(UUID id) {
        SyncConflict c = id == null ? null : cs.findById(SyncConflict.class, id).orElse(null);
        if (c == null || c.getDeletedAt() != null) throw notFound();
        try {
            assets.values(c.getAssetId());
        } catch (ApiError e) {
            throw notFound();
        }
        return c;
    }

    private static ApiError notFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "Conflict not found", "CONFLICT_NOT_FOUND");
    }

    private static JsonNode attributes(Map<String, Object> values) {
        ObjectNode out = JSON.createObjectNode();
        values.forEach((k, v) -> {
            if (k.startsWith("attributes.")) out.set(k.substring("attributes.".length()), JSON.valueToTree(v));
        });
        return out;
    }

    private static JsonNode json(String text) {
        return text == null ? null : JSON.readTree(text);
    }

    private static ConflictView view(Row r, Map<UUID, String> names, Map<UUID, Map<String, Object>> current) {
        UUID assetId = (UUID) r.get("asset_id");
        String field = r.getString("field");
        Map<String, Object> values = current.getOrDefault(assetId, Map.of());
        return new ConflictView((UUID) r.get("id"), assetId, r.getString("code"), r.getString("name"), r.getString("sector_code"),
                (UUID) r.get("branch_id"), (UUID) r.get("device_id"), r.getString("device_name"), (UUID) r.get("membership_id"),
                names.get((UUID) r.get("membership_id")), field, json(r.getString("server_value")), json(r.getString("device_value")),
                JSON.valueToTree(values.get(field)), r.longValue("base_version"), SyncConflict.Status.valueOf(r.getString("status")),
                json(r.getString("resolved_value")), r.getString("resolved_by"), r.getOffsetDateTime("resolved_at"),
                r.getOffsetDateTime("created_at"), r.longValue("version"));
    }
}
