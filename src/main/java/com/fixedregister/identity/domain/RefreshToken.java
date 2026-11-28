package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A refresh token, stored only as a SHA-256 hash. Rotated on every use: the old row is revoked and points at its
 * replacement. All the tokens of one sign-in share a {@code familyId}; presenting a revoked token again revokes the
 * whole family (reuse detection). A family is one row on the sessions screen.
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken extends BaseModel {
    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    public static final String _organisationId = "organisationId";
    @Column(name = "organisation_id", nullable = false)
    private UUID organisationId;

    public static final String _tokenHash = "tokenHash";
    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    public static final String _familyId = "familyId";
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "device_name")
    private String deviceName;

    @Column(name = "ip")
    private String ip;

    @Column(name = "user_agent")
    private String userAgent;

    /** Sign-in methods of the session, comma-separated (e.g. {@code pwd}). */
    @Column(name = "amr")
    private String amr;

    @Column(name = "auth_time", nullable = false)
    private OffsetDateTime authTime;

    public static final String _lastUsedAt = "lastUsedAt";
    @Column(name = "last_used_at")
    private OffsetDateTime lastUsedAt;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _revokedAt = "revokedAt";
    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "replaced_by_id")
    private UUID replacedById;

    public boolean isActive(OffsetDateTime now) {
        return revokedAt == null && expiresAt.isAfter(now);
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

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public void setFamilyId(UUID familyId) {
        this.familyId = familyId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    public String getIp() {
        return ip;
    }

    public void setIp(String ip) {
        this.ip = ip;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getAmr() {
        return amr;
    }

    public void setAmr(String amr) {
        this.amr = amr;
    }

    public OffsetDateTime getAuthTime() {
        return authTime;
    }

    public void setAuthTime(OffsetDateTime authTime) {
        this.authTime = authTime;
    }

    public OffsetDateTime getLastUsedAt() {
        return lastUsedAt;
    }

    public void setLastUsedAt(OffsetDateTime lastUsedAt) {
        this.lastUsedAt = lastUsedAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(OffsetDateTime revokedAt) {
        this.revokedAt = revokedAt;
    }

    public UUID getReplacedById() {
        return replacedById;
    }

    public void setReplacedById(UUID replacedById) {
        this.replacedById = replacedById;
    }

    public static QueryBuilder<RefreshToken> query(EntityManager em) {
        return new QueryBuilder<>(em, RefreshToken.class);
    }
}
