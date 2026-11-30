package com.pointregister.identity.api;

import com.pointregister.config.AuthCookies;
import com.pointregister.config.SystemContext;
import com.pointregister.exception.ApiError;
import com.pointregister.identity.api.AuthRecords.*;
import com.pointregister.identity.application.AuthService;
import com.pointregister.identity.application.MeService;
import com.pointregister.identity.application.OAuthService;
import com.pointregister.identity.domain.UserIdentity;
import com.pointregister.utils.ApiResponse;
import com.pointregister.utils.RequestContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@NullMarked
@Tag(name = "Authentication")
@RequestMapping("/auth")
public class AuthController {
    private final AuthService authService;
    private final OAuthService oauthService;
    private final MeService meService;
    private final AuthCookies cookies;
    private final com.pointregister.identity.application.PasswordResetService passwordResets;
    private final com.pointregister.identity.application.AuthLimits limits;
    private final com.pointregister.identity.application.MfaService mfaService;
    private final com.pointregister.identity.application.NonceService nonces;

    public AuthController(AuthService authService, OAuthService oauthService, MeService meService, AuthCookies cookies,
                          com.pointregister.identity.application.PasswordResetService passwordResets,
                          com.pointregister.identity.application.AuthLimits limits,
                          com.pointregister.identity.application.MfaService mfaService,
                          com.pointregister.identity.application.NonceService nonces) {
        this.mfaService = mfaService;
        this.nonces = nonces;
        this.authService = authService;
        this.oauthService = oauthService;
        this.meService = meService;
        this.cookies = cookies;
        this.passwordResets = passwordResets;
        this.limits = limits;
    }

    @PostMapping("/signup")
    @Operation(summary = "Sign up with email and password, creating the organisation")
    public ResponseEntity<ApiResponse<AuthResponse>> signup(@Valid @RequestBody SignupRequest request,
                                                            HttpServletRequest http, HttpServletResponse response) {
        limits.signup(http);
        AuthService.SignedIn signedIn = authService.signup(request, http);
        cookies.setRefresh(response, signedIn.refreshToken());
        return new ResponseEntity<>(
                ApiResponse.success("Organisation created. Check your email to verify your address.", HttpStatus.CREATED, signedIn.response()),
                HttpStatus.CREATED);
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with email and password")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request,
                                                           HttpServletRequest http, HttpServletResponse response) {
        limits.signin(http, request.email());
        AuthService.SignedIn signedIn = authService.login(request, http);
        cookies.setRefresh(response, signedIn.refreshToken());
        return ResponseEntity.ok(ApiResponse.success(message(signedIn.response()), HttpStatus.OK, signedIn.response()));
    }

    static String message(AuthResponse response) {
        if (response.isMfaChallenge()) return "Enter the code from your authenticator app.";
        if (response.isEnrolOnly()) return "Your organisation requires two-factor authentication. Set it up to continue.";
        return "Signed in";
    }

    @PostMapping("/oauth/nonce")
    @Operation(summary = "A single-use nonce (10 minutes) to pass to Google or Apple; send it back with the ID token")
    public ResponseEntity<ApiResponse<com.pointregister.identity.application.NonceService.Nonce>> nonce(HttpServletRequest http,
                                                                                                         HttpServletResponse response) {
        limits.nonce(http);
        com.pointregister.identity.application.NonceService.Issued issued = nonces.issue();
        // the binding secret stays in an HttpOnly cookie: only this client can finish the sign-in with the nonce
        cookies.setNonceBinding(response, issued.binding(), java.time.Duration.ofSeconds(issued.nonce().expiresIn()));
        return ResponseEntity.ok(ApiResponse.success("Nonce issued", HttpStatus.OK, issued.nonce()));
    }

    @PostMapping("/reconfirm")
    @Operation(summary = "Confirm it's you (password, or an authenticator or recovery code) before a sensitive action; returns a fresh access token")
    public ResponseEntity<ApiResponse<AuthResponse>> reconfirm(@Valid @RequestBody ReconfirmRequest request, HttpServletRequest http) {
        limits.signin(http, "reconfirm:" + RequestContext.current().userId());
        return ResponseEntity.ok(ApiResponse.success("Confirmed", HttpStatus.OK, authService.reconfirm(request, cookies.readRefresh(http))));
    }

    @PostMapping("/mfa/send")
    @Operation(summary = "During a two-step sign-in: send a code by sms or email (when the person has that backup)")
    public ResponseEntity<ApiResponse<com.pointregister.identity.application.OneTimeCodes.Sent>> sendMfaCode(
            @Valid @RequestBody com.pointregister.identity.api.MfaRecords.SendCodeRequest request, HttpServletRequest http) {
        limits.signin(http, "mfa-send");
        return ResponseEntity.ok(ApiResponse.success("Code sent", HttpStatus.OK, mfaService.sendChallengeCode(request.challengeId(), request.method())));
    }

    @PostMapping("/mfa/verify")
    @Operation(summary = "Complete a sign-in with an authenticator code or a recovery code")
    public ResponseEntity<ApiResponse<AuthResponse>> verifyMfa(@Valid @RequestBody com.pointregister.identity.api.MfaRecords.MfaVerifyRequest request,
                                                               HttpServletRequest http, HttpServletResponse response) {
        AuthService.SignedIn signedIn = authService.verifyMfa(request, http);
        cookies.setRefresh(response, signedIn.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Signed in", HttpStatus.OK, signedIn.response()));
    }

    @PostMapping("/google")
    @Operation(summary = "Sign in or sign up with a Google ID token")
    public ResponseEntity<ApiResponse<OAuthResult>> google(@Valid @RequestBody OAuthRequest request,
                                                           HttpServletRequest http, HttpServletResponse response) {
        return oauthResponse(oauthService.signIn(UserIdentity.Provider.GOOGLE, request, http), response);
    }

    @PostMapping("/apple")
    @Operation(summary = "Sign in or sign up with an Apple ID token")
    public ResponseEntity<ApiResponse<OAuthResult>> apple(@Valid @RequestBody OAuthRequest request,
                                                          HttpServletRequest http, HttpServletResponse response) {
        return oauthResponse(oauthService.signIn(UserIdentity.Provider.APPLE, request, http), response);
    }

    @PostMapping("/link/confirm")
    @Operation(summary = "Link a Google or Apple account to an existing account (password or emailed code)")
    public ResponseEntity<ApiResponse<OAuthResult>> confirmLink(@Valid @RequestBody LinkConfirmRequest request,
                                                                HttpServletRequest http, HttpServletResponse response) {
        return oauthResponse(oauthService.confirmLink(request, http), response);
    }

    private ResponseEntity<ApiResponse<OAuthResult>> oauthResponse(OAuthResult result, HttpServletResponse response) {
        String message = switch (result.outcome()) {
            case SIGNED_IN -> "Signed in";
            case MFA_REQUIRED -> "Enter the code from your authenticator app.";
            case MFA_ENROLMENT_REQUIRED -> "Your organisation requires two-factor authentication. Set it up to continue.";
            case LINK_REQUIRED -> "An account with this email exists. Confirm it to link your sign-in.";
            case SIGNUP_DETAILS_REQUIRED -> "Tell us your organisation name and region to finish signing up.";
        };
        if (result.refreshToken() != null) cookies.setRefresh(response, result.refreshToken());
        return ResponseEntity.ok(ApiResponse.success(message, HttpStatus.OK, result));
    }

    @PostMapping("/password/forgot")
    @Operation(summary = "Email a password reset code and link (answers the same whether or not the email has an account)")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        limits.passwordReset(http);
        passwordResets.forgot(request.email(), http);
        return ResponseEntity.ok(ApiResponse.success("If the email has an account, a reset code is on its way.", HttpStatus.OK, null));
    }

    @PostMapping("/password/reset")
    @Operation(summary = "Set a new password with the emailed link or code; signs out every device")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                                           HttpServletRequest http, HttpServletResponse response) {
        limits.passwordReset(http);
        passwordResets.reset(request.token(), request.email(), request.code(), request.password(), http);
        cookies.clearRefresh(response);
        return ResponseEntity.ok(ApiResponse.success("Password changed. Sign in with your new password.", HttpStatus.OK, null));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate the refresh token (cookie) and get a new access token")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(@RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                                             HttpServletRequest http, HttpServletResponse response) {
        // a cross-site form cannot set this header, so the cookie alone never refreshes
        if (requestedWith == null || requestedWith.isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Missing X-Requested-With header", "HEADER_REQUIRED");
        }
        try {
            AuthService.SignedIn signedIn = authService.refresh(cookies.readRefresh(http), http);
            cookies.setRefresh(response, signedIn.refreshToken());
            return ResponseEntity.ok(ApiResponse.success("Session refreshed", HttpStatus.OK, signedIn.response()));
        } catch (ApiError e) {
            if (e.getStatus() == HttpStatus.UNAUTHORIZED) cookies.clearRefresh(response);
            throw e;
        }
    }

    /** Public: authenticated by the refresh cookie, so it works after the access token has expired. */
    @PostMapping("/logout")
    @Operation(summary = "Sign out of the current session (refresh cookie)")
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest http, HttpServletResponse response) {
        authService.logout(cookies.readRefresh(http));
        cookies.clearRefresh(response);
        return ResponseEntity.ok(ApiResponse.success("Signed out", HttpStatus.OK, null));
    }

    // Sessions live under /auth because the refresh cookie is scoped to /auth: it marks the current session.

    @GetMapping("/sessions")
    @Operation(summary = "Active sessions (devices) of the person")
    public ResponseEntity<ApiResponse<java.util.List<MeService.SessionInfo>>> sessions(HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Sessions retrieved successfully", HttpStatus.OK,
                meService.sessions(cookies.readRefresh(http))));
    }

    @DeleteMapping("/sessions/{id}")
    @Operation(summary = "Sign out one session")
    public ResponseEntity<ApiResponse<Void>> revokeSession(@PathVariable java.util.UUID id) {
        meService.revokeSession(id);
        return ResponseEntity.ok(ApiResponse.success("Session signed out", HttpStatus.OK, null));
    }

    @DeleteMapping("/sessions")
    @Operation(summary = "Sign out every session except this one")
    public ResponseEntity<ApiResponse<Integer>> revokeOtherSessions(HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success("Other sessions signed out", HttpStatus.OK,
                meService.revokeOtherSessions(cookies.readRefresh(http))));
    }

    @PostMapping("/switch-organisation")
    @Operation(summary = "Get tokens for another organisation the person belongs to")
    public ResponseEntity<ApiResponse<AuthResponse>> switchOrganisation(@Valid @RequestBody SwitchOrganisationRequest request,
                                                                        HttpServletRequest http, HttpServletResponse response) {
        RequestContext ctx = RequestContext.current();
        String refresh = cookies.readRefresh(http);
        AuthService.SignedIn signedIn = SystemContext.run(() -> authService.switchOrganisation(
                ctx.userId(), request.organisationId(), ctx.amr(), ctx.authTime(), ctx.sessionId(), refresh, http));
        cookies.setRefresh(response, signedIn.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Organisation switched", HttpStatus.OK, signedIn.response()));
    }

    @PostMapping("/email/verify")
    @Operation(summary = "Verify the email address with the emailed code or link token")
    public ResponseEntity<ApiResponse<Void>> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        authService.verifyEmail(RequestContext.current().userId(), request);
        return ResponseEntity.ok(ApiResponse.success("Email verified", HttpStatus.OK, null));
    }

    @PostMapping("/email/resend")
    @Operation(summary = "Send a new verification email")
    public ResponseEntity<ApiResponse<Void>> resendVerification() {
        authService.resendVerification(RequestContext.current().userId());
        return ResponseEntity.ok(ApiResponse.success("Verification email sent", HttpStatus.OK, null));
    }
}
