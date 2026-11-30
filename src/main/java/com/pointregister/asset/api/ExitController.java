package com.pointregister.asset.api;

import com.pointregister.asset.application.ExitService;
import com.pointregister.asset.domain.AssetExit;
import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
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

/** Asset exits: sold, donated, scrapped, destroyed, lost, stolen, returned to the lessor. */
@RestController
@RequestMapping("/asset-exits")
@NullMarked
@Tag(name = "Asset exits")
public class ExitController {
    private static final int MAX_PAGE_SIZE = 100;

    private final ExitService exits;

    public ExitController(ExitService exits) {
        this.exits = exits;
    }

    @GetMapping
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Exits, newest first (?status=PENDING_APPROVAL|COMPLETED|REJECTED|CANCELLED&type=&branchId=&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<ExitService.ExitView>>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) AssetExit.@Nullable Status status,
            @RequestParam(required = false) AssetExit.@Nullable Type type,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Exits retrieved successfully", HttpStatus.OK,
                exits.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, type, branchId, sector)));
    }

    @PostMapping
    @PreAuthorize("@access.can('EXIT_REQUEST')")
    @Operation(summary = "Request an exit with evidence; completes at once when no approval rule applies")
    public ResponseEntity<ApiResponse<ExitService.ExitView>> request(@RequestBody ExitService.NewExit request) {
        return new ResponseEntity<>(ApiResponse.success("Exit requested", HttpStatus.CREATED, exits.request(request)), HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One exit with its approval steps")
    public ResponseEntity<ApiResponse<ExitService.ExitView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Exit retrieved successfully", HttpStatus.OK, exits.get(id)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@access.can('EXIT_APPROVE')")
    @Operation(summary = "Approve (approve: true) or reject (approve: false, with a note) the current step")
    public ResponseEntity<ApiResponse<ExitService.ExitView>> decide(@PathVariable UUID id, @RequestBody ExitService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Decision recorded", HttpStatus.OK, exits.decide(id, request)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("@access.can('EXIT_REQUEST') or @access.can('EXIT_APPROVE')")
    @Operation(summary = "Withdraw a pending exit (the requester or an approver)")
    public ResponseEntity<ApiResponse<ExitService.ExitView>> cancel(@PathVariable UUID id,
                                                                   @RequestBody(required = false) ExitService.@Nullable Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Exit cancelled", HttpStatus.OK, exits.cancel(id, request)));
    }
}
