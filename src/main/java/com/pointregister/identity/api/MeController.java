package com.pointregister.identity.api;

import com.pointregister.identity.api.AuthRecords.*;
import com.pointregister.identity.application.MeService;
import com.pointregister.identity.application.MfaService;
import com.pointregister.identity.application.AuthService;
import com.pointregister.utils.ApiResponse;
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
    private final com.pointregister.config.AuthCookies cookies;
    private final com.pointregister.identity.application.PhoneService phones;
    private final com.pointregister.identity.application.WorkEmailService workEmails;

    public MeController(MeService meService, MfaService mfaService, AuthService authService,
                        com.pointregister.config.AuthCookies cookies,
                        com.pointregister.identity.application.PhoneService phones,
                        com.pointregister.identity.application.WorkEmailService workEmails) {
        this.phones = phones;
        this.workEmails = workEmails;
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

    @PostMapping("/phone")
    @Operation(summary = "Send a code by SMS to a phone number (E.164; Ghana numbers may be typed as 024 123 4567)")
    public ResponseEntity<ApiResponse<com.pointregister.identity.application.OneTimeCodes.Sent>> phone(@Valid @RequestBody PhoneRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Code sent", HttpStatus.OK, phones.start(request.phone())));
    }

    @PostMapping("/phone/verify")
    @Operation(summary = "Verify the phone number with the SMS code; returns the profile")
    public ResponseEntity<ApiResponse<SessionView>> verifyPhone(@Valid @RequestBody OneTimeCodeRequest request) {
        phones.verify(request.code());
        return ResponseEntity.ok(ApiResponse.success("Phone number verified", HttpStatus.OK, meService.me()));
    }

    @PostMapping("/work-email")
    @Operation(summary = "Apple relay users: send a code to a work email")
    public ResponseEntity<ApiResponse<com.pointregister.identity.application.OneTimeCodes.Sent>> workEmail(@Valid @RequestBody WorkEmailRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Code sent", HttpStatus.OK, workEmails.start(request.email())));
    }

    @PostMapping("/work-email/verify")
    @Operation(summary = "Verify the work email with the emailed code; returns the profile")
    public ResponseEntity<ApiResponse<SessionView>> verifyWorkEmail(@Valid @RequestBody OneTimeCodeRequest request) {
        workEmails.verify(request.code());
        return ResponseEntity.ok(ApiResponse.success("Work email verified", HttpStatus.OK, meService.me()));
    }

    @PostMapping("/mfa/sms")
    @Operation(summary = "Turn on text message codes as a backup: sends a code to the verified phone (needs a recent sign-in)")
    public ResponseEntity<ApiResponse<MfaRecords.BackupSetup>> smsFactor() {
        return ResponseEntity.ok(ApiResponse.success("Code sent", HttpStatus.OK,
                mfaService.startBackup(com.pointregister.identity.domain.MfaFactor.Type.SMS)));
    }

    @PostMapping("/mfa/sms/confirm")
    @Operation(summary = "Confirm text message codes with the code sent")
    public ResponseEntity<ApiResponse<MfaRecords.MfaStatus>> confirmSms(@Valid @RequestBody OneTimeCodeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Text message codes are on", HttpStatus.OK,
                mfaService.confirmBackup(com.pointregister.identity.domain.MfaFactor.Type.SMS, request.code())));
    }

    @PostMapping("/mfa/email")
    @Operation(summary = "Turn on email codes as a backup: sends a code to the contact email (needs a recent sign-in)")
    public ResponseEntity<ApiResponse<MfaRecords.BackupSetup>> emailFactor() {
        return ResponseEntity.ok(ApiResponse.success("Code sent", HttpStatus.OK,
                mfaService.startBackup(com.pointregister.identity.domain.MfaFactor.Type.EMAIL)));
    }

    @PostMapping("/mfa/email/confirm")
    @Operation(summary = "Confirm email codes with the code sent")
    public ResponseEntity<ApiResponse<MfaRecords.MfaStatus>> confirmEmail(@Valid @RequestBody OneTimeCodeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Email codes are on", HttpStatus.OK,
                mfaService.confirmBackup(com.pointregister.identity.domain.MfaFactor.Type.EMAIL, request.code())));
    }

    @PutMapping("/active-sector")
    @Operation(summary = "Set the sector the person works in (the sector switcher); sectorCode null for All sectors")
    public ResponseEntity<ApiResponse<SessionView>> activeSector(@RequestBody ActiveSectorRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Active sector saved", HttpStatus.OK, meService.setActiveSector(request)));
    }

    @PutMapping("/active-branch")
    @Operation(summary = "Set the branch the person works in; branchId null for All branches (everything in reach)")
    public ResponseEntity<ApiResponse<SessionView>> activeBranch(@Valid @RequestBody ActiveBranchRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Active branch saved", HttpStatus.OK, meService.setActiveBranch(request)));
    }

}
