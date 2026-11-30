package com.pointregister.sync.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Asset-code numbers reserved for one device, for codes it makes offline: prefix + number + suffix. */
@Entity
@Table(name = "device_code_block")
public class DeviceCodeBlock extends OrganisationRecord {
    public static final String _deviceId = "deviceId";
    @Column(name = "device_id", nullable = false)
    private UUID deviceId;

    @Column(name = "scope_key", nullable = false)
    private String scopeKey;

    @Column(name = "counter_name", nullable = false)
    private String counterName;

    @Column(name = "prefix", nullable = false)
    private String prefix;

    @Column(name = "suffix", nullable = false)
    private String suffix;

    @Column(name = "width", nullable = false)
    private int width;

    @Column(name = "range_from", nullable = false)
    private long rangeFrom;

    @Column(name = "range_to", nullable = false)
    private long rangeTo;

    @Column(name = "used_up_to", nullable = false)
    private long usedUpTo;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _returnedAt = "returnedAt";
    @Column(name = "returned_at")
    private OffsetDateTime returnedAt;

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public String getScopeKey() {
        return scopeKey;
    }

    public void setScopeKey(String scopeKey) {
        this.scopeKey = scopeKey;
    }

    public String getCounterName() {
        return counterName;
    }

    public void setCounterName(String counterName) {
        this.counterName = counterName;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getSuffix() {
        return suffix;
    }

    public void setSuffix(String suffix) {
        this.suffix = suffix;
    }

    public int getWidth() {
        return width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public long getRangeFrom() {
        return rangeFrom;
    }

    public void setRangeFrom(long rangeFrom) {
        this.rangeFrom = rangeFrom;
    }

    public long getRangeTo() {
        return rangeTo;
    }

    public void setRangeTo(long rangeTo) {
        this.rangeTo = rangeTo;
    }

    public long getUsedUpTo() {
        return usedUpTo;
    }

    public void setUsedUpTo(long usedUpTo) {
        this.usedUpTo = usedUpTo;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getReturnedAt() {
        return returnedAt;
    }

    public void setReturnedAt(OffsetDateTime returnedAt) {
        this.returnedAt = returnedAt;
    }

    /** Whether codes may still be drawn from it at {@code now}. */
    public boolean isOpen(OffsetDateTime now) {
        return returnedAt == null && expiresAt.isAfter(now);
    }

    public static QueryBuilder<DeviceCodeBlock> query(EntityManager em) {
        return new QueryBuilder<>(em, DeviceCodeBlock.class);
    }
}
