package com.fixedregister.access.api;

import com.fixedregister.access.api.AccessRecords.*;
import com.fixedregister.access.application.InvitationService;
import com.fixedregister.config.AuthCookies;
import com.fixedregister.factory.Pagination;
import com.fixedregister.identity.api.AuthRecords.AuthResponse;
import com.fixedregister.identity.application.AuthService;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@NullMarked
@Tag(name = "Invitations")
@RequestMapping("/invitations")
public class InvitationController {
    private static final int MAX_PAGE_SIZE = 100;

    private final InvitationService invitationService;
    private final AuthCookies cookies;

    public InvitationController(InvitationService invitationService, AuthCookies cookies) {
        this.invitationService = invitationService;
        this.cookies = cookies;
    }

    @GetMapping
    @PreAuthorize("@access.can('USER_INVITE')")
    @Operation(summary = "Invitations, newest first (?pending=true for open ones only)")
    public ResponseEntity<ApiResponse<PagedResult<InvitationView>>> list(@RequestParam(defaultValue = "0") int page,
                                                                         @RequestParam(defaultValue = "25") int size,
                                                                         @RequestParam(defaultValue = "true") boolean pending) {
        return ResponseEntity.ok(ApiResponse.success("Invitations retrieved successfully", HttpStatus.OK,
                invitationService.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), pending)));
    }

    @PostMapping
    @PreAuthorize("@access.can('USER_INVITE')")
    @Operation(summary = "Invite someone with a role, a home branch and a branch scope")
    public ResponseEntity<ApiResponse<InvitationView>> create(@Valid @RequestBody CreateInvitationRequest request) {
        return new ResponseEntity<>(
                ApiResponse.success("Invitation sent", HttpStatus.CREATED, invitationService.create(request)),
                HttpStatus.CREATED);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.can('USER_INVITE')")
    @Operation(summary = "Revoke an invitation")
    public ResponseEntity<ApiResponse<Void>> revoke(@PathVariable UUID id) {
        invitationService.revoke(id);
        return ResponseEntity.ok(ApiResponse.success("Invitation revoked", HttpStatus.OK, null));
    }

    @PostMapping("/{id}/resend")
    @PreAuthorize("@access.can('USER_INVITE')")
    @Operation(summary = "Send the invitation again with a new link (the old link stops working)")
    public ResponseEntity<ApiResponse<InvitationView>> resend(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Invitation sent again", HttpStatus.OK, invitationService.resend(id)));
    }

    @PostMapping("/preview")
    @Operation(summary = "Preview an invitation from its link (public; the token goes in the body, never the URL)")
    public ResponseEntity<ApiResponse<InvitationPreview>> preview(@Valid @RequestBody InvitationTokenRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Invitation retrieved successfully", HttpStatus.OK,
                invitationService.preview(request.token())));
    }

    @PostMapping("/accept")
    @Operation(summary = "Accept an invitation and sign in to the organisation (public)")
    public ResponseEntity<ApiResponse<AuthResponse>> accept(@Valid @RequestBody AcceptInvitationRequest request,
                                                            HttpServletRequest http, HttpServletResponse response) {
        AuthService.SignedIn signedIn = invitationService.accept(request, http);
        cookies.setRefresh(response, signedIn.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Welcome aboard", HttpStatus.OK, signedIn.response()));
    }
}
