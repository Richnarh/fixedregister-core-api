package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A period an asset was out of service. */
@Entity
@Table(name = "downtime")
public class Downtime extends OrganisationRecord {
    public enum Cause { BREAKDOWN, PREVENTIVE, WAITING_PARTS, WAITING_VENDOR, ACCIDENT, POWER, OTHER }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id")
    private UUID workOrderId;

    public static final String _faultRequestId = "faultRequestId";
    @Column(name = "fault_request_id")
    private UUID faultRequestId;

    public static final String _cause = "cause";
    @Enumerated(EnumType.STRING)
    @Column(name = "cause", nullable = false)
    private Cause cause;

    public static final String _reason = "reason";
    @Column(name = "reason")
    private String reason;

    public static final String _startedAt = "startedAt";
    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    public static final String _endedAt = "endedAt";
    @Column(name = "ended_at")
    private OffsetDateTime endedAt;

    public static final String _hours = "hours";
    @Column(name = "hours")
    private BigDecimal hours;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public UUID getFaultRequestId() {
        return faultRequestId;
    }

    public void setFaultRequestId(UUID faultRequestId) {
        this.faultRequestId = faultRequestId;
    }

    public Cause getCause() {
        return cause;
    }

    public void setCause(Cause cause) {
        this.cause = cause;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(OffsetDateTime endedAt) {
        this.endedAt = endedAt;
    }

    public BigDecimal getHours() {
        return hours;
    }

    public void setHours(BigDecimal hours) {
        this.hours = hours;
    }

    public static QueryBuilder<Downtime> query(EntityManager em) {
        return new QueryBuilder<>(em, Downtime.class);
    }
}
