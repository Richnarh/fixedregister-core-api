package com.pointregister.geo.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** An asset's last known position on the map (V61). */
@Entity
@Table(name = "asset_position")
public class AssetPosition extends OrganisationRecord {
    public enum Source { MANUAL, SCAN, IMPORT }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _lat = "lat";
    @Column(name = "lat", nullable = false)
    private BigDecimal lat;

    public static final String _lng = "lng";
    @Column(name = "lng", nullable = false)
    private BigDecimal lng;

    public static final String _accuracyM = "accuracyM";
    @Column(name = "accuracy_m")
    private BigDecimal accuracyM;

    public static final String _source = "source";
    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private Source source = Source.MANUAL;

    public static final String _recordedAt = "recordedAt";
    @Column(name = "recorded_at", nullable = false)
    private OffsetDateTime recordedAt;

    public static final String _recordedByMembershipId = "recordedByMembershipId";
    @Column(name = "recorded_by_membership_id")
    private UUID recordedByMembershipId;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public BigDecimal getLat() {
        return lat;
    }

    public void setLat(BigDecimal lat) {
        this.lat = lat;
    }

    public BigDecimal getLng() {
        return lng;
    }

    public void setLng(BigDecimal lng) {
        this.lng = lng;
    }

    public BigDecimal getAccuracyM() {
        return accuracyM;
    }

    public void setAccuracyM(BigDecimal accuracyM) {
        this.accuracyM = accuracyM;
    }

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source;
    }

    public OffsetDateTime getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(OffsetDateTime recordedAt) {
        this.recordedAt = recordedAt;
    }

    public UUID getRecordedByMembershipId() {
        return recordedByMembershipId;
    }

    public void setRecordedByMembershipId(UUID recordedByMembershipId) {
        this.recordedByMembershipId = recordedByMembershipId;
    }

    public static QueryBuilder<AssetPosition> query(EntityManager em) {
        return new QueryBuilder<>(em, AssetPosition.class);
    }
}
