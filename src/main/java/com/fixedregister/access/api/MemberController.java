package com.fixedregister.access.api;

import com.fixedregister.access.api.AccessRecords.*;
import com.fixedregister.access.application.MemberService;
import com.fixedregister.access.domain.Membership;
import com.fixedregister.factory.Pagination;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@NullMarked
@Tag(name = "Members")
public class MemberController {
    private static final int MAX_PAGE_SIZE = 100;

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping("/members")
    @PreAuthorize("@access.can('USER_MANAGE')")
    @Operation(summary = "Members with role, home branch and branch scope (?q=&status=&role=&needsHomeBranch=true)")
    public ResponseEntity<ApiResponse<PagedResult<MemberView>>> list(@RequestParam(defaultValue = "0") int page,
                                                                     @RequestParam(defaultValue = "25") int size,
                                                                     @RequestParam(required = false) @Nullable String q,
                                                                     @RequestParam(required = false) Membership.@Nullable Status status,
                                                                     @RequestParam(required = false) @Nullable String role,
                                                                     @RequestParam(defaultValue = "false") boolean needsHomeBranch) {
        return ResponseEntity.ok(ApiResponse.success("Members retrieved successfully", HttpStatus.OK,
                memberService.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), q, status, role, needsHomeBranch)));
    }

    @GetMapping("/members/{id}")
    @PreAuthorize("@access.can('USER_MANAGE')")
    @Operation(summary = "Fetch a member")
    public ResponseEntity<ApiResponse<MemberView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Member retrieved successfully", HttpStatus.OK, memberService.get(id)));
    }

    @PatchMapping("/members/{id}")
    @PreAuthorize("@access.can('USER_MANAGE')")
    @Operation(summary = "Change a member's role, status, home branch or branch scope (send the version read)")
    public ResponseEntity<ApiResponse<MemberView>> update(@PathVariable UUID id, @Valid @RequestBody UpdateMemberRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Member updated successfully", HttpStatus.OK, memberService.update(id, request)));
    }

    @DeleteMapping("/members/{id}")
    @PreAuthorize("@access.can('USER_MANAGE')")
    @Operation(summary = "Remove a member from the organisation")
    public ResponseEntity<ApiResponse<Void>> remove(@PathVariable UUID id) {
        memberService.remove(id);
        return ResponseEntity.ok(ApiResponse.success("Member removed", HttpStatus.OK, null));
    }

    @PostMapping("/organisation/transfer-ownership")
    @PreAuthorize("@access.can('OWNERSHIP_TRANSFER')")
    @Operation(summary = "Hand ownership to another member (needs a sign-in in the last 10 minutes)")
    public ResponseEntity<ApiResponse<MemberView>> transferOwnership(@Valid @RequestBody TransferOwnershipRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Ownership transferred. Your role is now Admin.", HttpStatus.OK,
                memberService.transferOwnership(request.membershipId())));
    }
}
