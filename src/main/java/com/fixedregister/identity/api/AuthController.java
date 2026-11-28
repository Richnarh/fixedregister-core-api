package com.fixedregister.identity.api;

import com.fixedregister.config.AuthCookies;
import com.fixedregister.config.SystemContext;
import com.fixedregister.exception.ApiError;
import com.fixedregister.identity.api.AuthRecords.*;
import com.fixedregister.identity.application.AuthService;
import com.fixedregister.identity.application.MeService;
import com.fixedregister.utils.ApiResponse;
import com.fixedregister.utils.RequestContext;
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
    private final MeService meService;
    private final AuthCookies cookies;

    public AuthController(AuthService authService, MeService meService, AuthCookies cookies) {
        this.authService = authService;
        this.meService = meService;
        this.cookies = cookies;
    }

    @PostMapping("/signup")
    @Operation(summary = "Sign up with email and password, creating the organisation")
    public ResponseEntity<ApiResponse<AuthResponse>> signup(@Valid @RequestBody SignupRequest request,
                                                            HttpServletRequest http, HttpServletResponse response) {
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
        AuthService.SignedIn signedIn = authService.login(request, http);
        cookies.setRefresh(response, signedIn.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Signed in", HttpStatus.OK, signedIn.response()));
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
                ctx.userId(), request.organisationId(), ctx.amr(), ctx.authTime(), refresh, http));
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
