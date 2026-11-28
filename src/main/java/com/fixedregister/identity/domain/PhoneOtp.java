package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A code sent by SMS to prove a phone number (6 digits, 5 minutes, 5 attempts); only its hash is stored. */
@Entity
@Table(name = "phone_otp")
public class PhoneOtp extends BaseModel {
    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    public static final String _phoneE164 = "phoneE164";
    @Column(name = "phone_e164", nullable = false, updatable = false)
    private String phoneE164;

    public static final String _codeHash = "codeHash";
    @Column(name = "code_hash", nullable = false)
    private String codeHash;

    public static final String _attempts = "attempts";
    @Column(name = "attempts", nullable = false)
    private int attempts;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _verifiedAt = "verifiedAt";
    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public String getPhoneE164() {
        return phoneE164;
    }

    public void setPhoneE164(String phoneE164) {
        this.phoneE164 = phoneE164;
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

    public OffsetDateTime getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(OffsetDateTime verifiedAt) {
        this.verifiedAt = verifiedAt;
    }

    public static QueryBuilder<PhoneOtp> query(EntityManager em) {
        return new QueryBuilder<>(em, PhoneOtp.class);
    }
}
