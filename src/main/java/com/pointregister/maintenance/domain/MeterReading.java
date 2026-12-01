package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A reading of an asset's meter (a number field: km, engine hours, cycles). */
@Entity
@Table(name = "meter_reading")
public class MeterReading extends OrganisationRecord {
    public enum Source { WEB, MOBILE, API, TRACKER }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _fieldKey = "fieldKey";
    @Column(name = "field_key", nullable = false)
    private String fieldKey;

    public static final String _value = "value";
    @Column(name = "value", nullable = false)
    private BigDecimal value;

    public static final String _readAt = "readAt";
    @Column(name = "read_at", nullable = false)
    private OffsetDateTime readAt;

    public static final String _source = "source";
    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private Source source = Source.WEB;

    public static final String _enteredByMembershipId = "enteredByMembershipId";
    @Column(name = "entered_by_membership_id")
    private UUID enteredByMembershipId;

    public static final String _isReset = "isReset";
    @Column(name = "is_reset", nullable = false)
    private boolean isReset;

    public static final String _resetReason = "resetReason";
    @Column(name = "reset_reason")
    private String resetReason;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public String getFieldKey() {
        return fieldKey;
    }

    public void setFieldKey(String fieldKey) {
        this.fieldKey = fieldKey;
    }

    public BigDecimal getValue() {
        return value;
    }

    public void setValue(BigDecimal value) {
        this.value = value;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(OffsetDateTime readAt) {
        this.readAt = readAt;
    }

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source;
    }

    public UUID getEnteredByMembershipId() {
        return enteredByMembershipId;
    }

    public void setEnteredByMembershipId(UUID enteredByMembershipId) {
        this.enteredByMembershipId = enteredByMembershipId;
    }

    public boolean isIsReset() {
        return isReset;
    }

    public void setIsReset(boolean isReset) {
        this.isReset = isReset;
    }

    public String getResetReason() {
        return resetReason;
    }

    public void setResetReason(String resetReason) {
        this.resetReason = resetReason;
    }

    public static QueryBuilder<MeterReading> query(EntityManager em) {
        return new QueryBuilder<>(em, MeterReading.class);
    }
}
