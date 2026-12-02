package com.pointregister.platform;

import com.pointregister.identity.application.AuthLimits;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.UUID;

/** The platform console API (platform staff only; see {@link PlatformGuard}). */
@RestController
@NullMarked
@Tag(name = "Platform")
@RequestMapping("/platform")
public class PlatformController {
    private final PlatformAuthService auth;
    private final PlatformService platform;
    private final AuthLimits limits;

    public PlatformController(PlatformAuthService auth, PlatformService platform, AuthLimits limits) {
        this.auth = auth;
        this.platform = platform;
        this.limits = limits;
    }

    public record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 128) String password) {
    }

    public record VerifyRequest(@NotBlank @Size(max = 4096) String stepToken, @NotBlank @Size(max = 10) String code) {
    }

    public record NoteRequest(@Nullable @Size(max = 1000) String note) {
    }

    public record ReasonRequest(@Nullable @Size(max = 1000) String reason) {
    }

    public record SupportSessionRequest(@NotNull UUID grantId) {
    }

    /** {@code minAppVersion}: the oldest mobile app version still supported; blank for the server's default. */
    public record MobileSettingsRequest(@Nullable @Size(max = 40) String minAppVersion) {
    }

    /** {@code organisationId}: the organisation to pilot the sector; {@code note}: why (at most 300 characters). */
    public record PilotRequest(@NotNull UUID organisationId, @Nullable @Size(max = 300) String note) {
    }

    @GetMapping("/sectors")
    @Operation(summary = "The sectors, each with its release (PILOT or LIVE), current template version and pilot organisations")
    public ResponseEntity<ApiResponse<List<PlatformService.SectorRow>>> sectors() {
        return ResponseEntity.ok(ApiResponse.success("Sectors retrieved", HttpStatus.OK, platform.sectors()));
    }

    @PostMapping("/sectors/{code}/pilots")
    @Operation(summary = "Put an organisation on a sector's pilot list: it may enable the sector before its release")
    public ResponseEntity<ApiResponse<List<PlatformService.SectorRow>>> addPilot(@PathVariable String code, @Valid @RequestBody PilotRequest request,
                                                                                 HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Pilot added", HttpStatus.OK,
                platform.addPilot(PlatformGuard.admin(http), code, request.organisationId(), request.note(), http)));
    }

    @DeleteMapping("/sectors/{code}/pilots/{organisationId}")
    @Operation(summary = "Take an organisation off a sector's pilot list (a sector it enabled stays enabled)")
    public ResponseEntity<ApiResponse<List<PlatformService.SectorRow>>> removePilot(@PathVariable String code, @PathVariable UUID organisationId,
                                                                                    HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Pilot removed", HttpStatus.OK,
                platform.removePilot(PlatformGuard.admin(http), code, organisationId, http)));
    }

    @GetMapping("/settings/mobile")
    @Operation(summary = "The mobile app's settings: the oldest version still supported")
    public ResponseEntity<ApiResponse<PlatformService.MobileSettings>> mobileSettings() {
        return ResponseEntity.ok(ApiResponse.success("Mobile settings retrieved", HttpStatus.OK, platform.mobileSettings()));
    }

    @PutMapping("/settings/mobile")
    @Operation(summary = "Set the oldest mobile app version still supported (older apps get 426 UPGRADE_REQUIRED); blank: the default")
    public ResponseEntity<ApiResponse<PlatformService.MobileSettings>> setMobileSettings(@Valid @RequestBody MobileSettingsRequest request,
                                                                                      HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Mobile settings saved", HttpStatus.OK,
                platform.setMinAppVersion(PlatformGuard.admin(http), request.minAppVersion(), http)));
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Platform sign-in, first step (the first time, it also returns the authenticator to set up)")
    public ResponseEntity<ApiResponse<PlatformAuthService.StepResponse>> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        limits.signin(http, "platform:" + request.email());
        return ResponseEntity.ok(ApiResponse.success("Enter the code from your authenticator app.", HttpStatus.OK,
                auth.login(request.email(), request.password(), http)));
    }

    @PostMapping("/auth/mfa/verify")
    @Operation(summary = "Platform sign-in, second step: the authenticator code")
    public ResponseEntity<ApiResponse<PlatformAuthService.TokenResponse>> verify(@Valid @RequestBody VerifyRequest request, HttpServletRequest http) {
        limits.signin(http, "platform-code");
        return ResponseEntity.ok(ApiResponse.success("Signed in", HttpStatus.OK, auth.verify(request.stepToken(), request.code(), http)));
    }

    @GetMapping("/organisations")
    @Operation(summary = "Organisations (?q=&status=&verification=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<PlatformService.OrganisationRow>>> organisations(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) @Nullable String q, @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable String verification) {
        return ResponseEntity.ok(ApiResponse.success("Organisations retrieved", HttpStatus.OK,
                platform.organisations(page, size, q, status, verification)));
    }

    @GetMapping("/organisations/{id}")
    @Operation(summary = "One organisation")
    public ResponseEntity<ApiResponse<PlatformService.OrganisationRow>> organisation(@PathVariable UUID id, HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Organisation retrieved", HttpStatus.OK, platform.view(PlatformGuard.admin(http), id, http)));
    }

    @GetMapping("/organisations/{id}/verification-documents")
    @Operation(summary = "The organisation's verification documents, with 5-minute links")
    public ResponseEntity<ApiResponse<List<PlatformService.DocumentRow>>> documents(@PathVariable UUID id, HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Documents retrieved", HttpStatus.OK, platform.documents(PlatformGuard.admin(http), id, http)));
    }

    @PostMapping("/organisations/{id}/verify")
    @Operation(summary = "Approve a pending verification")
    public ResponseEntity<ApiResponse<PlatformService.OrganisationRow>> verifyOrganisation(@PathVariable UUID id,
                                                                                        @Valid @RequestBody(required = false) @Nullable NoteRequest request,
                                                                                        HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Organisation verified", HttpStatus.OK,
                platform.verify(PlatformGuard.admin(http), id, request == null ? null : request.note(), http)));
    }

    @PostMapping("/organisations/{id}/reject")
    @Operation(summary = "Reject a pending verification (with a note)")
    public ResponseEntity<ApiResponse<PlatformService.OrganisationRow>> reject(@PathVariable UUID id, @Valid @RequestBody NoteRequest request,
                                                                            HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Verification rejected", HttpStatus.OK,
                platform.reject(PlatformGuard.admin(http), id, request.note(), http)));
    }

    @PostMapping("/organisations/{id}/suspend")
    @Operation(summary = "Suspend an organisation (with a reason); its data is untouched")
    public ResponseEntity<ApiResponse<PlatformService.OrganisationRow>> suspend(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request,
                                                                             HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Organisation suspended", HttpStatus.OK,
                platform.setStatus(PlatformGuard.admin(http), id, true, request.reason(), http)));
    }

    @PostMapping("/organisations/{id}/reactivate")
    @Operation(summary = "Reactivate a suspended organisation")
    public ResponseEntity<ApiResponse<PlatformService.OrganisationRow>> reactivate(@PathVariable UUID id, HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Organisation reactivated", HttpStatus.OK,
                platform.setStatus(PlatformGuard.admin(http), id, false, null, http)));
    }

    @GetMapping("/organisations/{id}/support-grants")
    @Operation(summary = "The organisation's active support grants this admin may use")
    public ResponseEntity<ApiResponse<List<PlatformService.GrantRow>>> grants(@PathVariable UUID id, HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Support grants retrieved", HttpStatus.OK, platform.grants(PlatformGuard.admin(http), id, http)));
    }

    @PostMapping("/support-sessions")
    @Operation(summary = "Start a support session from a grant: a short-lived token for that organisation")
    public ResponseEntity<ApiResponse<PlatformService.SupportSession>> supportSession(@Valid @RequestBody SupportSessionRequest request,
                                                                                   HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Support session started", HttpStatus.OK,
                platform.startSupport(PlatformGuard.admin(http), request.grantId(), http)));
    }

    @GetMapping("/audit-log")
    @Operation(summary = "The platform's own audit log (?organisationId=)")
    public ResponseEntity<ApiResponse<PagedResult<PlatformService.AuditRow>>> auditLog(@RequestParam(defaultValue = "0") int page,
                                                                                    @RequestParam(defaultValue = "50") int size,
                                                                                    @RequestParam(required = false) @Nullable UUID organisationId) {
        return ResponseEntity.ok(ApiResponse.success("Platform audit log retrieved", HttpStatus.OK, platform.auditLog(page, size, organisationId)));
    }

    /** Registers the guard on the platform routes. */
    @Configuration
    static class Routes implements WebMvcConfigurer {
        private final PlatformGuard guard;

        Routes(PlatformGuard guard) {
            this.guard = guard;
        }

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(guard).addPathPatterns("/platform/**");
        }
    }
}
