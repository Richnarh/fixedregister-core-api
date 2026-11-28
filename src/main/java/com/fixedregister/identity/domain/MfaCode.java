package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A one-time code of an SMS or email factor: to confirm the factor ({@link Purpose#ENROL}) or to answer one sign-in
 * challenge ({@link Purpose#SIGN_IN}). 6 digits, 5 minutes, 5 attempts; only the hash is stored.
 */
@Entity
@Table(name = "mfa_code")
public class MfaCode extends BaseModel {
    public enum Purpose { ENROL, SIGN_IN }

    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    public static final String _factorId = "factorId";
    @Column(name = "factor_id", updatable = false)
    private UUID factorId;

    /** SMS or EMAIL: the send limits count by person, channel and purpose. */
    public static final String _channel = "channel";
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false)
    private MfaFactor.Type channel;

    public static final String _challengeId = "challengeId";
    @Column(name = "challenge_id", updatable = false)
    private UUID challengeId;

    public static final String _purpose = "purpose";
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, updatable = false)
    private Purpose purpose;

    public static final String _codeHash = "codeHash";
    @Column(name = "code_hash", nullable = false)
    private String codeHash;

    public static final String _attempts = "attempts";
    @Column(name = "attempts", nullable = false)
    private int attempts;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _usedAt = "usedAt";
    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public UUID getFactorId() {
        return factorId;
    }

    public void setFactorId(UUID factorId) {
        this.factorId = factorId;
    }

    public MfaFactor.Type getChannel() {
        return channel;
    }

    public void setChannel(MfaFactor.Type channel) {
        this.channel = channel;
    }

    public UUID getChallengeId() {
        return challengeId;
    }

    public void setChallengeId(UUID challengeId) {
        this.challengeId = challengeId;
    }

    public Purpose getPurpose() {
        return purpose;
    }

    public void setPurpose(Purpose purpose) {
        this.purpose = purpose;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(OffsetDateTime usedAt) {
        this.usedAt = usedAt;
    }

    public static QueryBuilder<MfaCode> query(EntityManager em) {
        return new QueryBuilder<>(em, MfaCode.class);
    }
}
