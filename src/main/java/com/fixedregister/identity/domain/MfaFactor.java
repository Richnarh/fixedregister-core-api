package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A second factor of a person. TOTP keeps its secret encrypted (AES-256-GCM); it counts once confirmed. */
@Entity
@Table(name = "mfa_factor")
public class MfaFactor extends BaseModel {
    public enum Type { TOTP, SMS, EMAIL }

    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    @com.fixedregister.audit.AuditIgnore
    @Column(name = "secret_encrypted")
    private byte[] secretEncrypted;

    public static final String _confirmedAt = "confirmedAt";
    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @Column(name = "last_used_at")
    private OffsetDateTime lastUsedAt;

    @Column(name = "last_used_step")
    private Long lastUsedStep;

    public boolean isConfirmed() {
        return confirmedAt != null;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public byte[] getSecretEncrypted() {
        return secretEncrypted;
    }

    public void setSecretEncrypted(byte[] secretEncrypted) {
        this.secretEncrypted = secretEncrypted;
    }

    public OffsetDateTime getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(OffsetDateTime confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public OffsetDateTime getLastUsedAt() {
        return lastUsedAt;
    }

    public void setLastUsedAt(OffsetDateTime lastUsedAt) {
        this.lastUsedAt = lastUsedAt;
    }

    public Long getLastUsedStep() {
        return lastUsedStep;
    }

    public void setLastUsedStep(Long lastUsedStep) {
        this.lastUsedStep = lastUsedStep;
    }

    public static QueryBuilder<MfaFactor> query(EntityManager em) {
        return new QueryBuilder<>(em, MfaFactor.class);
    }
}
