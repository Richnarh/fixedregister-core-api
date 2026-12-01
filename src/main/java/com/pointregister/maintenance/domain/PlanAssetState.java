package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Where one asset of a plan stands: its last service and its next due point. */
@Entity
@Table(name = "plan_asset_state")
public class PlanAssetState extends OrganisationRecord {
    public static final String _planId = "planId";
    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _lastDoneAt = "lastDoneAt";
    @Column(name = "last_done_at")
    private LocalDate lastDoneAt;

    public static final String _lastDoneMeter = "lastDoneMeter";
    @Column(name = "last_done_meter")
    private BigDecimal lastDoneMeter;

    public static final String _nextDueDate = "nextDueDate";
    @Column(name = "next_due_date")
    private LocalDate nextDueDate;

    public static final String _nextDueMeter = "nextDueMeter";
    @Column(name = "next_due_meter")
    private BigDecimal nextDueMeter;

    public static final String _projectedDueDate = "projectedDueDate";
    @Column(name = "projected_due_date")
    private LocalDate projectedDueDate;

    public UUID getPlanId() {
        return planId;
    }

    public void setPlanId(UUID planId) {
        this.planId = planId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public LocalDate getLastDoneAt() {
        return lastDoneAt;
    }

    public void setLastDoneAt(LocalDate lastDoneAt) {
        this.lastDoneAt = lastDoneAt;
    }

    public BigDecimal getLastDoneMeter() {
        return lastDoneMeter;
    }

    public void setLastDoneMeter(BigDecimal lastDoneMeter) {
        this.lastDoneMeter = lastDoneMeter;
    }

    public LocalDate getNextDueDate() {
        return nextDueDate;
    }

    public void setNextDueDate(LocalDate nextDueDate) {
        this.nextDueDate = nextDueDate;
    }

    public BigDecimal getNextDueMeter() {
        return nextDueMeter;
    }

    public void setNextDueMeter(BigDecimal nextDueMeter) {
        this.nextDueMeter = nextDueMeter;
    }

    public LocalDate getProjectedDueDate() {
        return projectedDueDate;
    }

    public void setProjectedDueDate(LocalDate projectedDueDate) {
        this.projectedDueDate = projectedDueDate;
    }

    public static QueryBuilder<PlanAssetState> query(EntityManager em) {
        return new QueryBuilder<>(em, PlanAssetState.class);
    }
}
