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

    /** Recovery codes are returned once, when they are made. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TotpConfirmed(UUID factorId, List<String> recoveryCodes) {
    }

    public record RecoveryCodes(List<String> recoveryCodes) {
    }

    public record FactorView(UUID id, String type, boolean confirmed, OffsetDateTime createdAt, OffsetDateTime lastUsedAt) {
    }

    public record MfaStatus(boolean enabled, List<FactorView> factors, int recoveryCodesLeft) {
    }
}
