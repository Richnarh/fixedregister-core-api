package com.fixedregister.identity.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fixedregister.organisation.api.BranchDTO;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Requests and responses of the sign-up, sign-in and session endpoints. */
public final class AuthRecords {
    private AuthRecords() {
    }

    public record SignupRequest(
            @NotBlank @Size(min = 2, max = 160) String organisationName,
            @NotBlank @Size(max = 4) String regionCode,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password,
            @Size(max = 160) String fullName) {
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record SwitchOrganisationRequest(@NotNull UUID organisationId) {
    }

    /** Either the 6-digit {@code code} or the link's {@code token}. */
    public record VerifyEmailRequest(@Size(max = 6) String code, @Size(max = 128) String token) {
    }

    public record UpdateProfileRequest(@Size(min = 1, max = 160) String fullName) {
    }

    public record ActiveBranchRequest(@NotNull UUID branchId) {
    }

    /** What sign-up, sign-in, refresh and organisation switch return; the refresh token travels in its cookie. */
    public record AuthResponse(String accessToken, String tokenType, long expiresIn, SessionView session) {
    }

    /** The signed-in person in their active organisation; also what {@code GET /me} returns. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SessionView(UserView user, OrganisationView organisation, MembershipView membership,
                              BranchDTO homeBranch, BranchDTO activeBranch, List<BranchDTO> accessibleBranches) {
    }

    public record UserView(UUID id, String email, String fullName, boolean emailVerified, String phoneE164,
                           boolean phoneVerified, boolean mfaEnabled) {
    }

    public record OrganisationView(UUID id, String code, String name, String status, String verificationStatus) {
    }

    public record MembershipView(UUID id, String role, String branchScope, List<String> permissions) {
    }

    /** One row of the organisation switcher. */
    public record OrganisationChoice(UUID id, String code, String name, String role, boolean active) {
    }
}
