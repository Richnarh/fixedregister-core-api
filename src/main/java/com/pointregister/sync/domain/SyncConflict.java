package com.pointregister.sync.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * An offline edit of an asset's field that also changed on the server after the device read it. The server value
 * stays until someone keeps it, takes the device's value or enters a merged one.
 */
@Entity
@Table(name = "sync_conflict")
public class SyncConflict extends OrganisationRecord {
    public enum Status { OPEN, KEPT_SERVER, KEPT_DEVICE, MERGED }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _deviceId = "deviceId";
    @Column(name = "device_id", nullable = false)
    private UUID deviceId;

    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    @Column(name = "field", nullable = false)
    private String field;

    @Column(name = "server_value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String serverValue;

    @Column(name = "device_value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String deviceValue;

    @Column(name = "base_version", nullable = false)
    private long baseVersion;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    @Column(name = "resolved_value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String resolvedValue;

    @Column(name = "resolved_by")
    private String resolvedBy;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public String getServerValue() {
        return serverValue;
    }

    public void setServerValue(String serverValue) {
        this.serverValue = serverValue;
    }

    public String getDeviceValue() {
        return deviceValue;
    }

    public void setDeviceValue(String deviceValue) {
        this.deviceValue = deviceValue;
    }

    public long getBaseVersion() {
        return baseVersion;
    }

    public void setBaseVersion(long baseVersion) {
        this.baseVersion = baseVersion;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getResolvedValue() {
        return resolvedValue;
    }

    public void setResolvedValue(String resolvedValue) {
        this.resolvedValue = resolvedValue;
    }

    public String getResolvedBy() {
        return resolvedBy;
    }

    public void setResolvedBy(String resolvedBy) {
        this.resolvedBy = resolvedBy;
    }

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(OffsetDateTime resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public static QueryBuilder<SyncConflict> query(EntityManager em) {
        return new QueryBuilder<>(em, SyncConflict.class);
    }
}
