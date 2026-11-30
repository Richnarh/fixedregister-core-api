package com.pointregister.sync.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A phone or tablet of one member, registered to sync. A revoked device is refused on every request. */
@Entity
@Table(name = "device")
public class Device extends OrganisationRecord {
    public enum Platform { ANDROID, IOS }

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false)
    private Platform platform;

    @Column(name = "app_version", nullable = false)
    private String appVersion;

    public static final String _lastSyncAt = "lastSyncAt";
    @Column(name = "last_sync_at")
    private OffsetDateTime lastSyncAt;

    @Column(name = "last_cursor")
    private String lastCursor;

    @Column(name = "synced_scope", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String syncedScope;

    /**
     * The sign-in session (refresh-token family) the device is on. Set when registered; later moved by
     * {@code DeviceService} with SQL only (never written by an update of the entity, so it bumps no version).
     */
    public static final String _sessionId = "sessionId";
    @com.pointregister.audit.AuditIgnore
    @Column(name = "session_id", updatable = false)
    private UUID sessionId;

    public UUID getSessionId() {
        return sessionId;
    }

    public void setSessionId(UUID sessionId) {
        this.sessionId = sessionId;
    }

    public static final String _revokedAt = "revokedAt";
    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "revoked_by")
    private String revokedBy;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Platform getPlatform() {
        return platform;
    }

    public void setPlatform(Platform platform) {
        this.platform = platform;
    }

    public String getAppVersion() {
        return appVersion;
    }

    public void setAppVersion(String appVersion) {
        this.appVersion = appVersion;
    }

    public OffsetDateTime getLastSyncAt() {
        return lastSyncAt;
    }

    public void setLastSyncAt(OffsetDateTime lastSyncAt) {
        this.lastSyncAt = lastSyncAt;
    }

    public String getLastCursor() {
        return lastCursor;
    }

    public void setLastCursor(String lastCursor) {
        this.lastCursor = lastCursor;
    }

    public String getSyncedScope() {
        return syncedScope;
    }

    public void setSyncedScope(String syncedScope) {
        this.syncedScope = syncedScope;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(OffsetDateTime revokedAt) {
        this.revokedAt = revokedAt;
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public void setRevokedBy(String revokedBy) {
        this.revokedBy = revokedBy;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public static QueryBuilder<Device> query(EntityManager em) {
        return new QueryBuilder<>(em, Device.class);
    }
}
