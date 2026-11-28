package com.fixedregister.identity.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Requests and responses of two-factor authentication. */
public final class MfaRecords {
    private MfaRecords() {
    }

    /** Answer a sign-in challenge with an authenticator code or a recovery code. */
    public record MfaVerifyRequest(@NotBlank @Size(max = 200) String challengeId,
                                   @Size(max = 10) String code,
                                   @Size(max = 20) String recoveryCode) {
    }

    /** A new authenticator: shown as a QR code ({@code otpauthUri}) with the key for typing in ({@code secret}). */
    public record TotpSetup(UUID factorId, String secret, String otpauthUri) {
    }

    public record CodeRequest(@NotBlank @Size(max = 20) String code) {
    }

    /**
     * Confirm a new authenticator with its first {@code code}. When it replaces one (a new phone), also send
     * {@code currentCode}: a code from the current authenticator, or a recovery code if the phone is lost.
     */
    public record ConfirmTotpRequest(@NotBlank @Size(max = 20) String code, @Size(max = 20) String currentCode) {
    }

    /**
     * Recovery codes are returned once, when they are made. {@code auth} is set when the confirmation completed a
     * sign-in that the organisation's 2FA policy held for enrolment.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TotpConfirmed(UUID factorId, List<String> recoveryCodes, AuthRecords.AuthResponse auth) {
    }

    public record RecoveryCodes(List<String> recoveryCodes) {
    }

    public record FactorView(UUID id, String type, boolean confirmed, OffsetDateTime createdAt, OffsetDateTime lastUsedAt) {
    }

    public record MfaStatus(boolean enabled, List<FactorView> factors, int recoveryCodesLeft) {
    }
}
