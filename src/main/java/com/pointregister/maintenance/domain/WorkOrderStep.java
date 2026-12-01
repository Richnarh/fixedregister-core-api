package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One step of a work order's timeline (append-only). */
@Entity
@Table(name = "work_order_step")
public class WorkOrderStep extends OrganisationRecord {
    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    public static final String _step = "step";
    @Column(name = "step", nullable = false)
    private String step;

    public static final String _fromStatus = "fromStatus";
    @Column(name = "from_status")
    private String fromStatus;

    public static final String _toStatus = "toStatus";
    @Column(name = "to_status")
    private String toStatus;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _data = "data";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "data", columnDefinition = "jsonb", nullable = false)
    private String data = "{}";

    public static final String _actorMembershipId = "actorMembershipId";
    @Column(name = "actor_membership_id")
    private UUID actorMembershipId;

    public static final String _occurredAt = "occurredAt";
    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public String getStep() {
        return step;
    }

    public void setStep(String step) {
        this.step = step;
    }

    public String getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(String fromStatus) {
        this.fromStatus = fromStatus;
    }

    public String getToStatus() {
        return toStatus;
    }

    public void setToStatus(String toStatus) {
        this.toStatus = toStatus;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    public UUID getActorMembershipId() {
        return actorMembershipId;
    }

    public void setActorMembershipId(UUID actorMembershipId) {
        this.actorMembershipId = actorMembershipId;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(OffsetDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public static QueryBuilder<WorkOrderStep> query(EntityManager em) {
        return new QueryBuilder<>(em, WorkOrderStep.class);
    }
}
