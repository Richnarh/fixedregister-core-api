package com.fixedregister.location.api;

import com.fixedregister.factory.Pagination;
import com.fixedregister.location.application.LocationService;
import com.fixedregister.location.domain.Location;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Sites, buildings, floors and rooms under branches. Reading needs BRANCH_VIEW, changing LOCATION_MANAGE; either way
 * only locations of reachable branches are found (others answer 404).
 */
@RestController
@NullMarked
@Tag(name = "Locations")
@RequestMapping("/locations")
public class LocationController {
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("name", "code", "type", "status", "createdAt");

    private final LocationService locations;

    public LocationController(LocationService locations) {
        this.locations = locations;
    }

    @GetMapping(params = "view=tree")
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "One branch's locations as a tree (?view=tree&branchId=...)")
    public ResponseEntity<ApiResponse<List<LocationDTO>>> tree(@RequestParam(required = false) @Nullable UUID branchId,
                                                               @RequestParam(defaultValue = "false") boolean includeClosed) {
        if (branchId == null) {
            throw new com.fixedregister.exception.ApiError(HttpStatus.BAD_REQUEST, "Choose the branch.", "BRANCH_REQUIRED");
        }
        return ResponseEntity.ok(ApiResponse.success("Locations retrieved successfully", HttpStatus.OK,
                locations.tree(branchId, includeClosed)));
    }

    @GetMapping
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "A page of reachable locations (?branchId=&type=&status=&q=&page=0&size=25&sort=name,asc)")
    public ResponseEntity<ApiResponse<PagedResult<LocationDTO>>> list(@RequestParam(defaultValue = "0") int page,
                                                                      @RequestParam(defaultValue = "25") int size,
                                                                      @RequestParam(required = false) @Nullable String sort,
                                                                      @RequestParam(required = false) @Nullable String q,
                                                                      @RequestParam(required = false) @Nullable UUID branchId,
                                                                      @RequestParam(required = false) Location.@Nullable Type type,
                                                                      @RequestParam(required = false) Location.@Nullable Status status) {
        Pageable pageable = Pagination.pageRequest(page, size, MAX_PAGE_SIZE);
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            if (SORTABLE.contains(field)) {
                Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
                pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(direction, field));
            }
        }
        return ResponseEntity.ok(ApiResponse.success("Locations retrieved successfully", HttpStatus.OK,
                locations.list(pageable, branchId, type, status, q)));
    }

    @PostMapping
    @PreAuthorize("@access.can('LOCATION_MANAGE')")
    @Operation(summary = "Add a site, building, floor or room (branchId, or parentId inside a location)")
    public ResponseEntity<ApiResponse<LocationDTO>> create(@Valid @RequestBody LocationDTO dto) {
        return new ResponseEntity<>(
                ApiResponse.success("Location created successfully", HttpStatus.CREATED, locations.create(dto)),
                HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "Fetch a location")
    public ResponseEntity<ApiResponse<LocationDTO>> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Location retrieved successfully", HttpStatus.OK, locations.findById(id)));
    }

    @GetMapping("/{id}/ancestors")
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "The location and the locations above it, from the top of its branch (breadcrumbs)")
    public ResponseEntity<ApiResponse<List<LocationDTO>>> ancestors(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Locations retrieved successfully", HttpStatus.OK, locations.ancestors(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@access.can('LOCATION_MANAGE')")
    @Operation(summary = "Edit a location (send the version read)")
    public ResponseEntity<ApiResponse<LocationDTO>> update(@PathVariable UUID id, @Valid @RequestBody LocationDTO dto) {
        return ResponseEntity.ok(ApiResponse.success("Location updated successfully", HttpStatus.OK, locations.update(id, dto)));
    }

    @PostMapping("/{id}/move")
    @PreAuthorize("@access.can('LOCATION_MANAGE')")
    @Operation(summary = "Move a location with everything inside it, within its branch")
    public ResponseEntity<ApiResponse<LocationDTO>> move(@PathVariable UUID id, @RequestBody MoveLocationRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Location moved successfully", HttpStatus.OK, locations.move(id, request)));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("@access.can('LOCATION_MANAGE')")
    @Operation(summary = "Close a location that holds no open locations")
    public ResponseEntity<ApiResponse<LocationDTO>> close(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Location closed", HttpStatus.OK, locations.close(id, version)));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("@access.can('LOCATION_MANAGE')")
    @Operation(summary = "Reopen a closed location")
    public ResponseEntity<ApiResponse<LocationDTO>> reopen(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Location reopened", HttpStatus.OK, locations.reopen(id, version)));
    }
}
