package com.pointregister.identity.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * The second step of a sign-in by a person with 2FA: issued after the first factor, answered with a code within
 * 5 minutes and at most 5 attempts. The client holds the token; only its hash is stored.
 */
@Entity
@Table(name = "mfa_challenge")
public class MfaChallenge extends BaseModel {
    public static final String _tokenHash = "tokenHash";
    @Column(name = "token_hash", nullable = false, unique = true, updatable = false)
    private String tokenHash;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** The organisation the sign-in will land in. */
    @Column(name = "organisation_id", updatable = false)
    private UUID organisationId;

    /** The first factor's methods, comma-separated (e.g. {@code pwd}). */
    @Column(name = "amr")
    private String amr;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public UUID getOrganisationId() {
        return organisationId;
    }

    public void setOrganisationId(UUID organisationId) {
        this.organisationId = organisationId;
    }

    public String getAmr() {
        return amr;
    }

    public void setAmr(String amr) {
        this.amr = amr;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public OffsetDateTime getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(OffsetDateTime usedAt) {
        this.usedAt = usedAt;
    }

    public static QueryBuilder<MfaChallenge> query(EntityManager em) {
        return new QueryBuilder<>(em, MfaChallenge.class);
    }
}
