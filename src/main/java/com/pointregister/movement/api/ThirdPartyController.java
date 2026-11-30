package com.pointregister.movement.api;

import com.pointregister.factory.Pagination;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.movement.application.ThirdPartyService.ThirdPartyInput;
import com.pointregister.movement.application.ThirdPartyService.ThirdPartyView;
import com.pointregister.movement.domain.ThirdParty;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

/**
 * The organisation's third parties (not on the platform) that may hold its assets. Reading needs MOVEMENT_VIEW or
 * THIRD_PARTY_MANAGE, changing THIRD_PARTY_MANAGE.
 */
@RestController
@NullMarked
@Tag(name = "Third parties")
@RequestMapping("/third-parties")
public class ThirdPartyController {
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("name", "type", "createdAt");

    private final ThirdPartyService thirdParties;

    public ThirdPartyController(ThirdPartyService thirdParties) {
        this.thirdParties = thirdParties;
    }

    @GetMapping
    @PreAuthorize("@access.can('MOVEMENT_VIEW') or @access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "A page of third parties (?q=&type=&active=&page=0&size=25&sort=name,asc)")
    public ResponseEntity<ApiResponse<PagedResult<ThirdPartyView>>> list(@RequestParam(defaultValue = "0") int page,
                                                                         @RequestParam(defaultValue = "25") int size,
                                                                         @RequestParam(required = false) @Nullable String sort,
                                                                         @RequestParam(required = false) @Nullable String q,
                                                                         @RequestParam(required = false) ThirdParty.@Nullable Type type,
                                                                         @RequestParam(required = false) @Nullable Boolean active) {
        Pageable pageable = Pagination.pageRequest(page, size, MAX_PAGE_SIZE);
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            if (SORTABLE.contains(field)) {
                Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
                pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(direction, field));
            }
        }
        return ResponseEntity.ok(ApiResponse.success("Third parties retrieved successfully", HttpStatus.OK,
                thirdParties.list(pageable, q, type, active)));
    }

    @PostMapping
    @PreAuthorize("@access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "Add a third party (name and type required)")
    public ResponseEntity<ApiResponse<ThirdPartyView>> create(@RequestBody ThirdPartyInput input) {
        return new ResponseEntity<>(ApiResponse.success("Third party created successfully", HttpStatus.CREATED,
                thirdParties.create(input)), HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('MOVEMENT_VIEW') or @access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "Fetch a third party, with what it holds now")
    public ResponseEntity<ApiResponse<ThirdPartyView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Third party retrieved successfully", HttpStatus.OK, thirdParties.get(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "Edit a third party (send the version read; an empty string clears a field)")
    public ResponseEntity<ApiResponse<ThirdPartyView>> update(@PathVariable UUID id, @RequestBody ThirdPartyInput input) {
        return ResponseEntity.ok(ApiResponse.success("Third party updated successfully", HttpStatus.OK, thirdParties.update(id, input)));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("@access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "Close a third party: it takes no new movements")
    public ResponseEntity<ApiResponse<ThirdPartyView>> close(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Third party closed", HttpStatus.OK, thirdParties.close(id, version)));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("@access.can('THIRD_PARTY_MANAGE')")
    @Operation(summary = "Reopen a closed third party")
    public ResponseEntity<ApiResponse<ThirdPartyView>> reopen(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Third party reopened", HttpStatus.OK, thirdParties.reopen(id, version)));
    }
}
