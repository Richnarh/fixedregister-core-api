package com.pointregister.sync.api;

import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.sync.application.DeviceService;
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
 * Devices of the mobile app: a member registers their own; they, or whoever holds {@code DEVICE_MANAGE}, list and
 * revoke them (Settings > Devices). Code blocks reserve asset-code numbers for registrations made offline.
 */
@RestController
@RequestMapping("/devices")
@NullMarked
@Tag(name = "Mobile sync")
public class DeviceController {
    private static final int MAX_PAGE_SIZE = 200;

    private final DeviceService devices;

    public DeviceController(DeviceService devices) {
        this.devices = devices;
    }

    @PostMapping
    @Operation(summary = "Register a device of the signed-in member: name, platform (ANDROID, IOS), appVersion")
    public ResponseEntity<ApiResponse<DeviceService.DeviceView>> register(@RequestBody DeviceService.NewDevice request) {
        return new ResponseEntity<>(ApiResponse.success("Device registered", HttpStatus.CREATED, devices.register(request)),
                HttpStatus.CREATED);
    }

    @GetMapping
    @Operation(summary = "Devices, newest first: the member's own; every member's with DEVICE_MANAGE "
            + "(?membershipId=&includeRevoked=true&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<DeviceService.DeviceView>>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) @Nullable UUID membershipId, @RequestParam(defaultValue = "false") boolean includeRevoked) {
        return ResponseEntity.ok(ApiResponse.success("Devices retrieved successfully", HttpStatus.OK,
                devices.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), membershipId, includeRevoked)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Revoke a device (own, or any with DEVICE_MANAGE): its next request is refused with 401 DEVICE_REVOKED")
    public ResponseEntity<ApiResponse<DeviceService.DeviceView>> revoke(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Device revoked", HttpStatus.OK, devices.revoke(id)));
    }

    @PostMapping("/{id}/code-blocks")
    @PreAuthorize("@access.can('ASSET_CREATE')")
    @Operation(summary = "Reserve asset-code numbers for offline registrations of a category (and branch): "
            + "{ categoryId, branchId, size } (default 50, at most 500)")
    public ResponseEntity<ApiResponse<DeviceService.BlockView>> reserve(@PathVariable UUID id, @RequestBody DeviceService.NewBlock request) {
        return new ResponseEntity<>(ApiResponse.success("Code numbers reserved", HttpStatus.CREATED, devices.reserve(id, request)),
                HttpStatus.CREATED);
    }

    @PostMapping("/{id}/code-blocks/{blockId}/return")
    @Operation(summary = "Return a block's unused numbers ({ usedUpTo }: the highest number the device used)")
    public ResponseEntity<ApiResponse<DeviceService.BlockView>> returnBlock(@PathVariable UUID id, @PathVariable UUID blockId,
                                                                           @RequestBody(required = false) DeviceService.@Nullable BlockReturn request) {
        return ResponseEntity.ok(ApiResponse.success("Code numbers returned", HttpStatus.OK, devices.returnBlock(id, blockId, request)));
    }
}
