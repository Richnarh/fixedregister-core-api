package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** One part of a store count: what the store held (when counted) and what was counted, and how the difference was resolved. */
@Entity
@Table(name = "store_count_line")
public class StoreCountLine extends OrganisationRecord {
    public enum Resolution { ADJUST, IGNORE }

    public static final String _countId = "countId";
    @Column(name = "count_id", nullable = false)
    private UUID countId;

    public static final String _partId = "partId";
    @Column(name = "part_id", nullable = false)
    private UUID partId;

    public static final String _expected = "expected";
    @Column(name = "expected", nullable = false)
    private BigDecimal expected = BigDecimal.ZERO;

    public static final String _counted = "counted";
    @Column(name = "counted")
    private BigDecimal counted;

    public static final String _countedAt = "countedAt";
    @Column(name = "counted_at")
    private OffsetDateTime countedAt;

    public static final String _countedByMembershipId = "countedByMembershipId";
    @Column(name = "counted_by_membership_id")
    private UUID countedByMembershipId;

    public static final String _resolution = "resolution";
    @Enumerated(EnumType.STRING)
    @Column(name = "resolution")
    private Resolution resolution;

    public static final String _resolutionNote = "resolutionNote";
    @Column(name = "resolution_note")
    private String resolutionNote;

    public static final String _movementId = "movementId";
    @Column(name = "movement_id")
    private UUID movementId;

    public UUID getCountId() {
        return countId;
    }

    public void setCountId(UUID countId) {
        this.countId = countId;
    }

    public UUID getPartId() {
        return partId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public BigDecimal getExpected() {
        return expected;
    }

    public void setExpected(BigDecimal expected) {
        this.expected = expected;
    }

    public BigDecimal getCounted() {
        return counted;
    }

    public void setCounted(BigDecimal counted) {
        this.counted = counted;
    }

    public OffsetDateTime getCountedAt() {
        return countedAt;
    }

    public void setCountedAt(OffsetDateTime countedAt) {
        this.countedAt = countedAt;
    }

    public UUID getCountedByMembershipId() {
        return countedByMembershipId;
    }

    public void setCountedByMembershipId(UUID countedByMembershipId) {
        this.countedByMembershipId = countedByMembershipId;
    }

    public Resolution getResolution() {
        return resolution;
    }

    public void setResolution(Resolution resolution) {
        this.resolution = resolution;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }

    public void setResolutionNote(String resolutionNote) {
        this.resolutionNote = resolutionNote;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public static QueryBuilder<StoreCountLine> query(EntityManager em) {
        return new QueryBuilder<>(em, StoreCountLine.class);
    }
}
