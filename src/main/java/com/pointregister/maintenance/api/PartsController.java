package com.pointregister.maintenance.api;

import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.application.PartsService;
import com.pointregister.maintenance.application.WorkOrderCostService;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Stores, parts and stock; a work order's labour, parts and other costs; members' labour rates. */
@RestController
@NullMarked
@Tag(name = "Maintenance: parts and costs")
public class PartsController {
    private static final int MAX_PAGE_SIZE = 100;

    private final PartsService parts;
    private final WorkOrderCostService costs;

    public PartsController(PartsService parts, WorkOrderCostService costs) {
        this.parts = parts;
        this.costs = costs;
    }

    // ---- stores

    @GetMapping("/stores")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Stores in reach (?branchId= narrows to it and those below; ?active=)")
    public ResponseEntity<ApiResponse<List<PartsService.StoreView>>> stores(@RequestParam(required = false) @Nullable UUID branchId,
                                                                           @RequestParam(required = false) @Nullable Boolean active) {
        return ResponseEntity.ok(ApiResponse.success("Stores retrieved successfully", HttpStatus.OK, parts.stores(branchId, active)));
    }

    @PostMapping("/stores")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "A store in a branch (optionally one of its locations)")
    public ResponseEntity<ApiResponse<PartsService.StoreView>> createStore(@RequestBody PartsService.StoreIn request) {
        return new ResponseEntity<>(ApiResponse.success("Store created", HttpStatus.CREATED, parts.createStore(request)), HttpStatus.CREATED);
    }

    @PatchMapping("/stores/{id}")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Rename a store, change its location, close or reopen it")
    public ResponseEntity<ApiResponse<PartsService.StoreView>> updateStore(@PathVariable UUID id, @RequestBody PartsService.StoreIn request) {
        return ResponseEntity.ok(ApiResponse.success("Store saved", HttpStatus.OK, parts.updateStore(id, request)));
    }

    // ---- parts

    @GetMapping("/parts")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The part catalogue with stock on hand in the stores in reach (?q=&category=&active=&belowMinimum=&branchId=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<PartsService.PartView>>> parts(@RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String category, @RequestParam(required = false) @Nullable Boolean active,
            @RequestParam(required = false) @Nullable Boolean belowMinimum, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Parts retrieved successfully", HttpStatus.OK,
                parts.parts(q, category, active, belowMinimum, branchId, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/parts")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "A part: number (unique), name, unit, category, compatible {categoryIds, assetIds}, preferred vendor")
    public ResponseEntity<ApiResponse<PartsService.PartView>> createPart(@RequestBody PartsService.PartIn request) {
        return new ResponseEntity<>(ApiResponse.success("Part created", HttpStatus.CREATED, parts.createPart(request)), HttpStatus.CREATED);
    }

    @GetMapping("/parts/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A part, with its stock on hand in the stores in reach")
    public ResponseEntity<ApiResponse<PartsService.PartView>> part(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Part retrieved successfully", HttpStatus.OK, parts.part(id)));
    }

    @PatchMapping("/parts/{id}")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Change a part (only the values sent)")
    public ResponseEntity<ApiResponse<PartsService.PartView>> updatePart(@PathVariable UUID id, @RequestBody PartsService.PartIn request) {
        return ResponseEntity.ok(ApiResponse.success("Part saved", HttpStatus.OK, parts.updatePart(id, request)));
    }

    @GetMapping("/parts/{id}/stock")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The part's stock in each store in reach: quantity, average cost, value, levels, below minimum, reorder suggestion")
    public ResponseEntity<ApiResponse<List<PartsService.StockView>>> stock(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Stock retrieved successfully", HttpStatus.OK, parts.stock(id)));
    }

    @PatchMapping("/parts/{id}/stock")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "A store's minimum and reorder levels for the part")
    public ResponseEntity<ApiResponse<PartsService.StockView>> levels(@PathVariable UUID id, @RequestBody PartsService.Levels request) {
        return ResponseEntity.ok(ApiResponse.success("Levels saved", HttpStatus.OK, parts.setLevels(id, request)));
    }

    // ---- stock movements

    @PostMapping("/part-movements")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Receive (quantity at a unit cost), adjust (signed quantity, with a reason) or transfer between stores")
    public ResponseEntity<ApiResponse<List<PartsService.MovementView>>> move(@RequestBody PartsService.MovementIn request) {
        return new ResponseEntity<>(ApiResponse.success("Stock moved", HttpStatus.CREATED, parts.move(request)), HttpStatus.CREATED);
    }

    @GetMapping("/part-movements")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Part movements of the stores in reach, newest first (?partId=&storeId=&workOrderId=&branchId=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<PartsService.MovementView>>> movements(@RequestParam(required = false) @Nullable UUID partId,
            @RequestParam(required = false) @Nullable UUID storeId, @RequestParam(required = false) @Nullable UUID workOrderId,
            @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Part movements retrieved successfully", HttpStatus.OK,
                parts.movements(partId, storeId, workOrderId, branchId, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    // ---- a work order's costs

    @GetMapping("/work-orders/{id}/costs")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The work order's labour, parts, vendor and other costs, totals, and the parts out on it")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> costs(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Costs retrieved successfully", HttpStatus.OK, costs.costs(id)));
    }

    @PostMapping("/work-orders/{id}/labour")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "A labour line: hours at a rate (the member's when left out), or a flat amount")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> addLabour(@PathVariable UUID id, @RequestBody WorkOrderCostService.LabourIn request) {
        return ResponseEntity.ok(ApiResponse.success("Labour recorded", HttpStatus.OK, costs.addLabour(id, request)));
    }

    @DeleteMapping("/work-orders/{id}/labour/{lineId}")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "Remove a labour line (?version= of the work order)")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> removeLabour(@PathVariable UUID id, @PathVariable UUID lineId,
                                                                             @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Labour removed", HttpStatus.OK, costs.removeLabour(id, lineId, version)));
    }

    @PostMapping("/work-orders/{id}/costs")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "A vendor charge (invoice amount and reference) or another cost")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> addCost(@PathVariable UUID id, @RequestBody WorkOrderCostService.CostIn request) {
        return ResponseEntity.ok(ApiResponse.success("Cost recorded", HttpStatus.OK, costs.addCost(id, request)));
    }

    @DeleteMapping("/work-orders/{id}/costs/{lineId}")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "Remove a vendor or other cost (?version= of the work order); parts are returned instead")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> removeCost(@PathVariable UUID id, @PathVariable UUID lineId,
                                                                           @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Cost removed", HttpStatus.OK, costs.removeCost(id, lineId, version)));
    }

    @PostMapping("/work-orders/{id}/parts")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "Issue parts from a store to the work (average cost now) or return them (at their issue cost)")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Costs>> parts(@PathVariable UUID id, @RequestBody WorkOrderCostService.PartsIn request) {
        return ResponseEntity.ok(ApiResponse.success("Parts recorded", HttpStatus.OK, costs.parts(id, request)));
    }

    // ---- labour rates

    public record RateIn(@Nullable BigDecimal rate) {
    }

    @GetMapping("/maintenance/labour-rates/{membershipId}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A member's hourly labour rate")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Rate>> rate(@PathVariable UUID membershipId) {
        return ResponseEntity.ok(ApiResponse.success("Rate retrieved successfully", HttpStatus.OK, costs.rate(membershipId)));
    }

    @PutMapping("/maintenance/labour-rates/{membershipId}")
    @PreAuthorize("@access.can('MAINTENANCE_SETTINGS')")
    @Operation(summary = "Set a member's hourly labour rate (null clears)")
    public ResponseEntity<ApiResponse<WorkOrderCostService.Rate>> setRate(@PathVariable UUID membershipId, @RequestBody RateIn request) {
        return ResponseEntity.ok(ApiResponse.success("Rate saved", HttpStatus.OK, costs.setRate(membershipId, request.rate())));
    }
}
