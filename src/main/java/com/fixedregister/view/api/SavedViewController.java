package com.fixedregister.view.api;

import com.fixedregister.asset.application.AssetService;
import com.fixedregister.factory.Pagination;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.ApiResponse;
import com.fixedregister.view.application.SavedViewService;
import com.fixedregister.view.application.SavedViewService.ViewDetail;
import com.fixedregister.view.application.SavedViewService.ViewInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Saved views of the asset list: your own and the organisation's shared ones. */
@RestController
@NullMarked
@Tag(name = "Saved views")
@RequestMapping("/saved-views")
public class SavedViewController {
    private static final int MAX_PAGE_SIZE = 100;

    private final SavedViewService views;

    public SavedViewController(SavedViewService views) {
        this.views = views;
    }

    @GetMapping
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Your views and the shared ones")
    public ResponseEntity<ApiResponse<List<ViewDetail>>> list() {
        return ResponseEntity.ok(ApiResponse.success("Views retrieved successfully", HttpStatus.OK, views.list()));
    }

    @PostMapping
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Save a view {name, shared?, filter (as POST /assets/search takes), columns?, sort?, descending?}")
    public ResponseEntity<ApiResponse<ViewDetail>> create(@RequestBody ViewInput input) {
        return new ResponseEntity<>(ApiResponse.success("View saved", HttpStatus.CREATED, views.create(input)), HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "A view")
    public ResponseEntity<ApiResponse<ViewDetail>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("View retrieved successfully", HttpStatus.OK, views.get(id)));
    }

    @GetMapping("/{id}/assets")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "A page of the assets the view finds (?page=0&size=25), within your own reach")
    public ResponseEntity<ApiResponse<PagedResult<AssetService.AssetView>>> run(@PathVariable UUID id,
                                                                               @RequestParam(defaultValue = "0") int page,
                                                                               @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Assets retrieved successfully", HttpStatus.OK,
                views.run(id, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Change your view (send the version read)")
    public ResponseEntity<ApiResponse<ViewDetail>> update(@PathVariable UUID id, @RequestBody ViewInput input) {
        return ResponseEntity.ok(ApiResponse.success("View updated", HttpStatus.OK, views.update(id, input)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Remove your view, or a shared one as Owner or Admin (?version=)")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        views.delete(id, version);
        return ResponseEntity.ok(ApiResponse.success("View removed", HttpStatus.OK, null));
    }
}
