package com.fixedregister.organisation.api;

import com.fixedregister.factory.Pagination;
import com.fixedregister.organisation.application.BranchService;
import com.fixedregister.organisation.domain.Branch;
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
import java.util.UUID;

/** The branch tree, limited to the branches the membership can reach. */
@RestController
@NullMarked
@Tag(name = "Branches")
@RequestMapping("/branches")
public class BranchController {
    private static final int MAX_PAGE_SIZE = 100;

    private final BranchService branchService;

    public BranchController(BranchService branchService) {
        this.branchService = branchService;
    }

    @GetMapping(params = "view=tree")
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "The reachable branches as a tree")
    public ResponseEntity<ApiResponse<List<BranchDTO>>> tree(@RequestParam(defaultValue = "false") boolean includeClosed) {
        return ResponseEntity.ok(ApiResponse.success("Branches retrieved successfully", HttpStatus.OK, branchService.tree(includeClosed)));
    }

    @GetMapping
    @PreAuthorize("@access.can('BRANCH_VIEW')")
    @Operation(summary = "A page of reachable branches (?page=0&size=25&sort=name,asc)")
    public ResponseEntity<ApiResponse<PagedResult<BranchDTO>>> list(@RequestParam(defaultValue = "0") int page,
                                                                    @RequestParam(defaultValue = "25") int size,
                                                                    @RequestParam(required = false) @Nullable String sort,
                                                                    @RequestParam(required = false) @Nullable String q,
                                                                    @RequestParam(required = false) Branch.@Nullable Status status) {
        Pageable pageable = Pagination.pageRequest(page, size, MAX_PAGE_SIZE);
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(direction, parts[0].trim()));
        }
        return ResponseEntity.ok(ApiResponse.success("Branches retrieved successfully", HttpStatus.OK, branchService.list(pageable, q, status)));
    }

    @PostMapping
    @PreAuthorize("@access.can('BRANCH_MANAGE', #dto.parentId)")
    @Operation(summary = "Create a branch")
    public ResponseEntity<ApiResponse<BranchDTO>> create(@Valid @RequestBody BranchDTO dto) {
        return new ResponseEntity<>(
                ApiResponse.success("Branch created successfully", HttpStatus.CREATED, branchService.create(dto)),
                HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('BRANCH_VIEW', #id)")
    @Operation(summary = "Fetch a branch")
    public ResponseEntity<ApiResponse<BranchDTO>> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Branch retrieved successfully", HttpStatus.OK, branchService.findById(id)));
    }

    @GetMapping("/{id}/ancestors")
    @PreAuthorize("@access.can('BRANCH_VIEW', #id)")
    @Operation(summary = "The branch and its ancestors from the root (breadcrumbs)")
    public ResponseEntity<ApiResponse<List<BranchDTO>>> ancestors(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Branches retrieved successfully", HttpStatus.OK, branchService.ancestors(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("@access.can('BRANCH_MANAGE', #id)")
    @Operation(summary = "Edit a branch (send the version read)")
    public ResponseEntity<ApiResponse<BranchDTO>> update(@PathVariable UUID id, @Valid @RequestBody BranchDTO dto) {
        return ResponseEntity.ok(ApiResponse.success("Branch updated successfully", HttpStatus.OK, branchService.update(id, dto)));
    }

    @PostMapping("/{id}/move")
    @PreAuthorize("@access.can('BRANCH_MANAGE', #id)")
    @Operation(summary = "Move a branch with its sub-branches under a new parent")
    public ResponseEntity<ApiResponse<BranchDTO>> move(@PathVariable UUID id, @Valid @RequestBody MoveBranchRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Branch moved successfully", HttpStatus.OK, branchService.move(id, request)));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("@access.can('BRANCH_MANAGE', #id)")
    @Operation(summary = "Close a branch that has no open sub-branches")
    public ResponseEntity<ApiResponse<BranchDTO>> close(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Branch closed", HttpStatus.OK, branchService.close(id, version)));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("@access.can('BRANCH_MANAGE', #id)")
    @Operation(summary = "Reopen a closed branch")
    public ResponseEntity<ApiResponse<BranchDTO>> reopen(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Branch reopened", HttpStatus.OK, branchService.reopen(id, version)));
    }
}
