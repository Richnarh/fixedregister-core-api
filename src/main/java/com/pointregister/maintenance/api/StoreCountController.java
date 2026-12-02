package com.pointregister.maintenance.api;

import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.application.StoreCountService;
import com.pointregister.maintenance.domain.StoreCount;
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

/** Store counts: the stock-take screen in parts mode. */
@RestController
@NullMarked
@Tag(name = "Maintenance: parts and costs")
public class StoreCountController {
    private static final int MAX_PAGE_SIZE = 100;

    private final StoreCountService counts;

    public StoreCountController(StoreCountService counts) {
        this.counts = counts;
    }

    @GetMapping("/store-counts")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Counts of the stores in reach, newest first (?storeId=&status=&branchId=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<StoreCountService.CountView>>> list(@RequestParam(required = false) @Nullable UUID storeId,
            @RequestParam(required = false) StoreCount.@Nullable Status status, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Counts retrieved successfully", HttpStatus.OK,
                counts.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), storeId, status, branchId)));
    }

    @GetMapping("/store-counts/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "One count: each part's on hand, counted, difference and its value, and how it was resolved")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Count retrieved successfully", HttpStatus.OK, counts.get(id)));
    }

    @PostMapping("/store-counts")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "A draft count of a store {storeId, name?, note?}")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> create(@RequestBody StoreCountService.NewCount request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Count created successfully", HttpStatus.CREATED, counts.create(request)));
    }

    @PostMapping("/store-counts/{id}/start")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Start counting {version}: a line for each part the store holds")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> start(@PathVariable UUID id, @RequestBody StoreCountService.Version request) {
        return ResponseEntity.ok(ApiResponse.success("Count started", HttpStatus.OK, counts.start(id, request)));
    }

    @PostMapping("/store-counts/{id}/counts")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Parts counted {lines: [{partId, counted}]}; counted again, the latest stands")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> record(@PathVariable UUID id, @RequestBody StoreCountService.Counts request) {
        return ResponseEntity.ok(ApiResponse.success("Counts recorded", HttpStatus.OK, counts.record(id, request)));
    }

    @PostMapping("/store-counts/{id}/finish")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Finish counting {version}: the differences to review")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> finish(@PathVariable UUID id, @RequestBody StoreCountService.Version request) {
        return ResponseEntity.ok(ApiResponse.success("Counting finished", HttpStatus.OK, counts.finish(id, request)));
    }

    @PostMapping("/store-counts/{id}/close")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Post the differences as adjustments {version, note?, ignore?: [{partId, note}]}")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> close(@PathVariable UUID id, @RequestBody StoreCountService.Close request) {
        return ResponseEntity.ok(ApiResponse.success("Count closed", HttpStatus.OK, counts.close(id, request)));
    }

    @PostMapping("/store-counts/{id}/cancel")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Cancel a count that is not closed {note?}; nothing is posted")
    public ResponseEntity<ApiResponse<StoreCountService.CountView>> cancel(@PathVariable UUID id,
            @RequestBody(required = false) StoreCountService.@Nullable Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Count cancelled", HttpStatus.OK, counts.cancel(id, request)));
    }
}
