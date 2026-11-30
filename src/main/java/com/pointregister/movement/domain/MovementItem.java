package com.pointregister.movement.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One asset of a movement. It is {@code held} (holds the asset) from the request until the asset is received, and
 * while a shortage is unresolved; one held item per asset (unique index).
 */
@Entity
@Table(name = "movement_item")
public class MovementItem extends OrganisationRecord {
    public enum Status { PENDING, DISPATCHED, RECEIVED, SHORT }

    public enum Difference { SHORT, DAMAGED }

    public enum Resolution { FOUND, REPAIRED, CLAIMED, WRITTEN_OFF }


    public static final String _movementId = "movementId";
    @Column(name = "movement_id", nullable = false, updatable = false)
    private UUID movementId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING;

    public static final String _held = "held";
    @Column(name = "held", nullable = false)
    private boolean held = true;

    public static final String _fromLocationId = "fromLocationId";
    @Column(name = "from_location_id", updatable = false)
    private UUID fromLocationId;

    /** The asset's status when requested, put back when it comes home. */
    public static final String _priorStatus = "priorStatus";
    @Column(name = "prior_status", nullable = false, updatable = false)
    private String priorStatus;

    public static final String _value = "value";
    @Column(name = "value", updatable = false, precision = 14, scale = 2)
    private BigDecimal value;

    public static final String _conditionAtDispatch = "conditionAtDispatch";
    @Column(name = "condition_at_dispatch")
    private String conditionAtDispatch;

    public static final String _conditionAtReceipt = "conditionAtReceipt";
    @Column(name = "condition_at_receipt")
    private String conditionAtReceipt;

    public static final String _dispatchedAt = "dispatchedAt";
    @Column(name = "dispatched_at")
    private OffsetDateTime dispatchedAt;

    public static final String _receivedAt = "receivedAt";
    @Column(name = "received_at")
    private OffsetDateTime receivedAt;

    public static final String _difference = "difference";
    @Enumerated(EnumType.STRING)
    @Column(name = "difference")
    private Difference difference;

    public static final String _differenceNote = "differenceNote";
    @Column(name = "difference_note")
    private String differenceNote;

    public static final String _reportedAt = "reportedAt";
    @Column(name = "reported_at")
    private OffsetDateTime reportedAt;

    public static final String _resolution = "resolution";
    @Enumerated(EnumType.STRING)
    @Column(name = "resolution")
    private Resolution resolution;

    public static final String _resolutionNote = "resolutionNote";
    @Column(name = "resolution_note")
    private String resolutionNote;

    public static final String _resolvedAt = "resolvedAt";
    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    public static final String _resolvedBy = "resolvedBy";
    @Column(name = "resolved_by")
    private String resolvedBy;

    /** A difference reported and not yet resolved: on the exceptions list. */
    public boolean isException() {
        return difference != null && resolution == null;
    }


    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public boolean isHeld() {
        return held;
    }

    public void setHeld(boolean held) {
        this.held = held;
    }

    public UUID getFromLocationId() {
        return fromLocationId;
    }

    public void setFromLocationId(UUID fromLocationId) {
        this.fromLocationId = fromLocationId;
    }

    public String getPriorStatus() {
        return priorStatus;
    }

    public void setPriorStatus(String priorStatus) {
        this.priorStatus = priorStatus;
    }

    public BigDecimal getValue() {
        return value;
    }

    public void setValue(BigDecimal value) {
        this.value = value;
    }

    public String getConditionAtDispatch() {
        return conditionAtDispatch;
    }

    public void setConditionAtDispatch(String conditionAtDispatch) {
        this.conditionAtDispatch = conditionAtDispatch;
    }

    public String getConditionAtReceipt() {
        return conditionAtReceipt;
    }

    public void setConditionAtReceipt(String conditionAtReceipt) {
        this.conditionAtReceipt = conditionAtReceipt;
    }

    public OffsetDateTime getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(OffsetDateTime dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public OffsetDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(OffsetDateTime receivedAt) {
        this.receivedAt = receivedAt;
    }

    public Difference getDifference() {
        return difference;
    }

    public void setDifference(Difference difference) {
        this.difference = difference;
    }

    public String getDifferenceNote() {
        return differenceNote;
    }

    public void setDifferenceNote(String differenceNote) {
        this.differenceNote = differenceNote;
    }

    public OffsetDateTime getReportedAt() {
        return reportedAt;
    }

    public void setReportedAt(OffsetDateTime reportedAt) {
        this.reportedAt = reportedAt;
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

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(OffsetDateTime resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public String getResolvedBy() {
        return resolvedBy;
    }

    public void setResolvedBy(String resolvedBy) {
        this.resolvedBy = resolvedBy;
    }

    public static QueryBuilder<MovementItem> query(EntityManager em) {
        return new QueryBuilder<>(em, MovementItem.class);
    }
}
