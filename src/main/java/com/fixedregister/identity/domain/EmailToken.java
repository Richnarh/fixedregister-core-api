package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An emailed code and link (verify email, reset password, link an account, confirm a work email). Only hashes are stored. */
@Entity
@Table(name = "email_token")
public class EmailToken extends BaseModel {
    public enum Purpose { VERIFY, RESET, LINK, WORK_EMAIL }

    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    public static final String _purpose = "purpose";
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false)
    private Purpose purpose;

    /** The address a {@link Purpose#WORK_EMAIL} code confirms. */
    public static final String _email = "email";
    @Column(name = "email", columnDefinition = "citext")
    private String email;

    public static final String _tokenHash = "tokenHash";
    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "code_hash")
    private String codeHash;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _usedAt = "usedAt";
    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    public boolean isUsable(OffsetDateTime now) {
        return usedAt == null && expiresAt.isAfter(now);
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public Purpose getPurpose() {
        return purpose;
    }

    public void setPurpose(Purpose purpose) {
        this.purpose = purpose;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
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

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public static QueryBuilder<EmailToken> query(EntityManager em) {
        return new QueryBuilder<>(em, EmailToken.class);
    }
}
