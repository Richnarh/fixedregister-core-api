package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** A checklist task of a work order and its result. */
@Entity
@Table(name = "work_order_task")
public class WorkOrderTask extends OrganisationRecord {
    public enum Result { PASS, FAIL, NA }

    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    public static final String _seq = "seq";
    @Column(name = "seq", nullable = false)
    private int seq;

    public static final String _text = "text";
    @Column(name = "text", nullable = false)
    private String text;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private MaintenancePlanTask.Kind kind = MaintenancePlanTask.Kind.CHECK;

    public static final String _unit = "unit";
    @Column(name = "unit")
    private String unit;

    public static final String _failRaisesCorrective = "failRaisesCorrective";
    @Column(name = "fail_raises_corrective", nullable = false)
    private boolean failRaisesCorrective;

    public static final String _result = "result";
    @Enumerated(EnumType.STRING)
    @Column(name = "result")
    private Result result;

    public static final String _value = "value";
    @Column(name = "value")
    private BigDecimal value;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public int getSeq() {
        return seq;
    }

    public void setSeq(int seq) {
        this.seq = seq;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public MaintenancePlanTask.Kind getKind() {
        return kind;
    }

    public void setKind(MaintenancePlanTask.Kind kind) {
        this.kind = kind;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public boolean isFailRaisesCorrective() {
        return failRaisesCorrective;
    }

    public void setFailRaisesCorrective(boolean failRaisesCorrective) {
        this.failRaisesCorrective = failRaisesCorrective;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }

    public BigDecimal getValue() {
        return value;
    }

    public void setValue(BigDecimal value) {
        this.value = value;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<WorkOrderTask> query(EntityManager em) {
        return new QueryBuilder<>(em, WorkOrderTask.class);
    }
}
