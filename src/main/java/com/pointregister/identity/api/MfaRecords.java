package com.pointregister.identity.api;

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

    /** {@code destination}: where an SMS or email factor's codes go, masked (null for the authenticator). */
    public record FactorView(UUID id, String type, boolean confirmed, OffsetDateTime createdAt, OffsetDateTime lastUsedAt,
                             String destination) {
    }

    /** A backup factor waiting for its code: where the code went and the timers, in seconds. */
    public record BackupSetup(UUID factorId, String type, String destination, long expiresIn, long resendIn) {
    }

    /** Ask for a sign-in code by {@code sms} or {@code email} for an open challenge. */
    public record SendCodeRequest(@NotBlank @Size(max = 200) String challengeId, @NotBlank @Size(max = 10) String method) {
    }

    public record MfaStatus(boolean enabled, List<FactorView> factors, int recoveryCodesLeft) {
    }
}
