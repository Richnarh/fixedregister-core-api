package com.fixedregister.identity.api;

import com.fixedregister.identity.api.AuthRecords.*;
import com.fixedregister.identity.application.MeService;
import com.fixedregister.identity.application.MfaService;
import com.fixedregister.identity.application.AuthService;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@NullMarked
@Tag(name = "Me")
@RequestMapping("/me")
public class MeController {
    private final MeService meService;
    private final MfaService mfaService;
    private final AuthService authService;
    private final com.fixedregister.config.AuthCookies cookies;

    public MeController(MeService meService, MfaService mfaService, AuthService authService,
                        com.fixedregister.config.AuthCookies cookies) {
        this.meService = meService;
        this.mfaService = mfaService;
        this.authService = authService;
        this.cookies = cookies;
    }

    @GetMapping
    @Operation(summary = "The signed-in person, organisation, membership and branches")
    public ResponseEntity<ApiResponse<SessionView>> me() {
        return ResponseEntity.ok(ApiResponse.success("Profile retrieved successfully", HttpStatus.OK, meService.me()));
    }

    @PatchMapping
    @Operation(summary = "Update the profile")
    public ResponseEntity<ApiResponse<SessionView>> update(@Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Profile updated successfully", HttpStatus.OK, meService.updateProfile(request)));
    }

    @GetMapping("/organisations")
    @Operation(summary = "Organisations for the switcher")
    public ResponseEntity<ApiResponse<List<OrganisationChoice>>> organisations() {
        return ResponseEntity.ok(ApiResponse.success("Organisations retrieved successfully", HttpStatus.OK, meService.organisations()));
    }

    @GetMapping("/mfa")
    @Operation(summary = "Two-factor status: factors and recovery codes left")
    public ResponseEntity<ApiResponse<MfaRecords.MfaStatus>> mfa() {
        return ResponseEntity.ok(ApiResponse.success("Two-factor status retrieved", HttpStatus.OK, mfaService.status()));
    }

    @PostMapping("/mfa/totp/setup")
    @Operation(summary = "Start setting up an authenticator app (QR code URI and key)")
    public ResponseEntity<ApiResponse<MfaRecords.TotpSetup>> totpSetup() {
        return ResponseEntity.ok(ApiResponse.success("Scan the QR code with your authenticator app", HttpStatus.OK, mfaService.startTotp()));
    }

    @PostMapping("/mfa/totp/confirm")
    @Operation(summary = "Confirm the authenticator app with a first code; returns recovery codes once")
    public ResponseEntity<ApiResponse<MfaRecords.TotpConfirmed>> totpConfirm(@Valid @RequestBody MfaRecords.ConfirmTotpRequest request,
                                                                             jakarta.servlet.http.HttpServletRequest http,
                                                                             jakarta.servlet.http.HttpServletResponse response) {
        // with an enrol-only token this also completes the held sign-in: full tokens and the refresh cookie
        AuthService.EnrolmentResult result = authService.confirmTotp(request, http);
        cookies.setRefresh(response, result.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Two-factor authentication is on", HttpStatus.OK, result.confirmed()));
    }

    @PostMapping("/mfa/recovery-codes")
    @Operation(summary = "New recovery codes (needs a recent sign-in and a current code)")
    public ResponseEntity<ApiResponse<MfaRecords.RecoveryCodes>> recoveryCodes(@Valid @RequestBody MfaRecords.CodeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("New recovery codes", HttpStatus.OK, mfaService.regenerateRecoveryCodes(request.code())));
    }

    @DeleteMapping("/mfa/{factorId}")
    @Operation(summary = "Remove a factor (needs a recent sign-in and a current code)")
    public ResponseEntity<ApiResponse<MfaRecords.MfaStatus>> removeFactor(@PathVariable java.util.UUID factorId,
                                                                          @Valid @RequestBody MfaRecords.CodeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Factor removed", HttpStatus.OK, mfaService.removeFactor(factorId, request.code())));
    }

    @PutMapping("/active-branch")
    @Operation(summary = "Set the branch the person works in")
    public ResponseEntity<ApiResponse<SessionView>> activeBranch(@Valid @RequestBody ActiveBranchRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Active branch saved", HttpStatus.OK, meService.setActiveBranch(request)));
    }

}
