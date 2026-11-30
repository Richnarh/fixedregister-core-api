package com.pointregister.inventory.api;

import com.pointregister.factory.Pagination;
import com.pointregister.inventory.application.InventoryService;
import com.pointregister.inventory.application.InventorySnapshots;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The inventory at every level, now or "as at" the end of a past day, the assets behind each number, and the month-end
 * snapshots (INVENTORY_VIEW). Only the branches and sectors the person reaches are counted.
 */
@RestController
@NullMarked
@Tag(name = "Inventory")
@RequestMapping("/inventory")
public class InventoryController {
    private static final int MAX_PAGE_SIZE = 100;

    private final InventoryService inventory;
    private final InventorySnapshots snapshots;

    public InventoryController(InventoryService inventory, InventorySnapshots snapshots) {
        this.inventory = inventory;
        this.snapshots = snapshots;
    }

    @GetMapping
    @PreAuthorize("@access.can('INVENTORY_VIEW')")
    @Operation(summary = "The inventory by level: organisation (the branch tree), branch (id: the branch and those below), "
            + "location (branchId, or id: a location), custodian, sector or category (id: a category); branchId and sector "
            + "narrow any level; asAt a past day, rebuilt from the ledger")
    public ResponseEntity<ApiResponse<InventoryService.Inventory>> get(
            @RequestParam(required = false) @Nullable String level,
            @RequestParam(required = false) @Nullable UUID id,
            @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate asAt) {
        return ResponseEntity.ok(ApiResponse.success("Inventory retrieved successfully", HttpStatus.OK,
                inventory.inventory(InventoryRules.level(level), id, branchId, sector, asAt)));
    }

    @GetMapping("/assets")
    @PreAuthorize("@access.can('INVENTORY_VIEW')")
    @Operation(summary = "The assets behind a number, with where each one is (its location, or the movement it is on); "
            + "filters branchId (and below; exactBranch=true for that branch only, as the location level counts), locationId (and below) or noLocation, custodianMembershipId or noCustodian, sector, "
            + "categoryId (and below), status; asAt a past day")
    public ResponseEntity<ApiResponse<PagedResult<InventoryService.InventoryAsset>>> assets(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable Boolean exactBranch,
            @RequestParam(required = false) @Nullable UUID locationId,
            @RequestParam(required = false) @Nullable Boolean noLocation,
            @RequestParam(required = false) @Nullable UUID custodianMembershipId,
            @RequestParam(required = false) @Nullable Boolean noCustodian,
            @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @Nullable UUID categoryId,
            @RequestParam(required = false) @Nullable List<String> status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate asAt) {
        InventoryService.AssetFilter filter = new InventoryService.AssetFilter(branchId, locationId, noLocation, custodianMembershipId,
                noCustodian, sector, categoryId, status, exactBranch);
        return ResponseEntity.ok(ApiResponse.success("Assets retrieved successfully", HttpStatus.OK,
                inventory.assets(filter, asAt, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @GetMapping("/snapshots")
    @PreAuthorize("@access.can('INVENTORY_VIEW')")
    @Operation(summary = "The month-end snapshots, newest first (members who reach every branch and sector)")
    public ResponseEntity<ApiResponse<List<InventorySnapshots.SnapshotView>>> snapshots() {
        return ResponseEntity.ok(ApiResponse.success("Snapshots retrieved successfully", HttpStatus.OK, snapshots.list()));
    }

    @GetMapping("/snapshots/{period}/check")
    @PreAuthorize("@access.can('INVENTORY_VIEW')")
    @Operation(summary = "Compare a month-end snapshot (period: the month's last day) with the inventory rebuilt from the "
            + "ledger at the moment it was taken")
    public ResponseEntity<ApiResponse<InventorySnapshots.Check>> check(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate period) {
        return ResponseEntity.ok(ApiResponse.success("Snapshot checked", HttpStatus.OK, snapshots.check(period)));
    }
}
