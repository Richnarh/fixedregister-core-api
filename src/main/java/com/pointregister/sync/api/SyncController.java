package com.pointregister.sync.api;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.sync.application.SyncChangesService;
import com.pointregister.sync.application.SyncConflictService;
import com.pointregister.sync.application.SyncPushService;
import com.pointregister.sync.domain.SyncConflict;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * The sync API of the mobile app ({@code X-Device-Id} and {@code X-App-Version} on every request): the change feed and
 * the push of offline actions. And the conflict review of the web.
 */
@RestController
@RequestMapping("/sync")
@NullMarked
@Tag(name = "Mobile sync")
public class SyncController {
    public static final String DEVICE_HEADER = "X-Device-Id";
    public static final String VERSION_HEADER = "X-App-Version";
    private static final int MAX_PAGE_SIZE = 200;

    private final SyncChangesService changes;
    private final SyncPushService push;
    private final SyncConflictService conflicts;

    public SyncController(SyncChangesService changes, SyncPushService push, SyncConflictService conflicts) {
        this.changes = changes;
        this.push = push;
        this.conflicts = conflicts;
    }

    @GetMapping("/changes")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "What changed since the cursor (?since=, none for the first sync; &limit=500, at most 1000): "
            + "{ changes: [{ entity, op (upsert, delete), id, version, data }], cursor, hasMore, reset }")
    public ResponseEntity<ApiResponse<SyncChangesService.Page>> changes(
            @RequestHeader(value = DEVICE_HEADER, required = false) @Nullable String deviceId,
            @RequestHeader(value = VERSION_HEADER, required = false) @Nullable String appVersion,
            @RequestParam(required = false) @Nullable String since, @RequestParam(required = false) @Nullable Integer limit) {
        return ResponseEntity.ok(ApiResponse.success("Changes retrieved successfully", HttpStatus.OK,
                changes.changes(device(deviceId), since, limit, appVersion)));
    }

    @PostMapping("/push")
    @Operation(summary = "Offline actions, applied in order (at most 200): each { type, idempotencyKey, entityId, baseVersion, "
            + "data, occurredAt, gps }; one result each: applied, duplicate, conflict or rejected")
    public ResponseEntity<ApiResponse<SyncPushService.PushResult>> push(
            @RequestHeader(value = DEVICE_HEADER, required = false) @Nullable String deviceId,
            @RequestHeader(value = VERSION_HEADER, required = false) @Nullable String appVersion,
            @RequestBody SyncPushService.Push request) {
        return ResponseEntity.ok(ApiResponse.success("Actions processed", HttpStatus.OK, push.push(device(deviceId), request, appVersion)));
    }

    @GetMapping("/conflicts")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Offline edits that clashed with the server, oldest first "
            + "(?status=OPEN|KEPT_SERVER|KEPT_DEVICE|MERGED&assetId=&branchId= (and below)&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<SyncConflictService.ConflictView>>> conflicts(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) SyncConflict.@Nullable Status status, @RequestParam(required = false) @Nullable UUID assetId,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Conflicts retrieved successfully", HttpStatus.OK,
                conflicts.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, assetId, branchId, sector)));
    }

    @GetMapping("/conflicts/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One conflict: the server's value then, the device's, and the asset's now")
    public ResponseEntity<ApiResponse<SyncConflictService.ConflictView>> conflict(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Conflict retrieved successfully", HttpStatus.OK, conflicts.get(id)));
    }

    @PostMapping("/conflicts/{id}/resolve")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Settle a conflict: { version, resolution: KEEP_SERVER | KEEP_DEVICE | MERGE, value (MERGE) }")
    public ResponseEntity<ApiResponse<SyncConflictService.ConflictView>> resolve(@PathVariable UUID id,
                                                                                @RequestBody SyncConflictService.Resolve request) {
        return ResponseEntity.ok(ApiResponse.success("Conflict resolved", HttpStatus.OK, conflicts.resolve(id, request)));
    }

    @GetMapping("/held")
    @Operation(summary = "Offline actions held for review (a typed code already in use): own devices'; every member's with "
            + "DEVICE_MANAGE and reach over every branch and sector")
    public ResponseEntity<ApiResponse<PagedResult<SyncConflictService.HeldView>>> held(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Held actions retrieved successfully", HttpStatus.OK,
                conflicts.held(Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    /** The device sending the request: 400 {@code DEVICE_REQUIRED}, {@code DEVICE_ID_INVALID}. */
    static UUID device(@Nullable String header) {
        if (header == null || header.isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send the device's id in " + DEVICE_HEADER + ".", "DEVICE_REQUIRED");
        }
        try {
            return UUID.fromString(header.trim());
        } catch (IllegalArgumentException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, DEVICE_HEADER + " is not a device id.", "DEVICE_ID_INVALID");
        }
    }
}
