package com.pointregister.asset.api;

import com.pointregister.asset.application.AssetFilter;
import com.pointregister.asset.application.AssetSearch;
import com.pointregister.asset.application.AssetService;
import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Asset search with every filter at once (POST, so the filter can carry attribute conditions). */
@RestController
@NullMarked
@Tag(name = "Assets")
@RequestMapping("/assets/search")
public class AssetSearchController {
    static final int MAX_PAGE_SIZE = 100;

    private final AssetSearch search;

    public AssetSearchController(AssetSearch search) {
        this.search = search;
    }

    /** {@code sort}: name, code, createdAt, updatedAt, acquisitionDate, acquisitionCost or status; default newest first. */
    /** {@code page} from 0; {@code size} 1 to 100 (25 when left out), clamped like every list. */
    public record SearchRequest(@Nullable AssetFilter filter, @Nullable Integer page, @Nullable Integer size,
                                @Nullable String sort, @Nullable Boolean descending) {
    }

    @PostMapping
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Search assets by text, sector, category, branch, location, custodian, status, condition, dates, cost, photos and field values")
    public ResponseEntity<ApiResponse<PagedResult<AssetService.AssetView>>> search(@Valid @RequestBody SearchRequest request) {
        int size = request.size() == null ? 25 : request.size();
        return ResponseEntity.ok(ApiResponse.success("Assets retrieved successfully", HttpStatus.OK,
                search.search(request.filter(), Pagination.pageRequest(request.page() == null ? 0 : request.page(), size, MAX_PAGE_SIZE), request.sort(),
                        Boolean.TRUE.equals(request.descending()))));
    }
}
