package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A task of a plan's checklist, copied into each work order. */
@Entity
@Table(name = "maintenance_plan_task")
public class MaintenancePlanTask extends OrganisationRecord {
    /** CHECK: pass or fail; VALUE: a measured value. */
    public enum Kind { CHECK, VALUE }

    public static final String _planId = "planId";
    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    public static final String _seq = "seq";
    @Column(name = "seq", nullable = false)
    private int seq;

    public static final String _text = "text";
    @Column(name = "text", nullable = false)
    private String text;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind = Kind.CHECK;

    public static final String _unit = "unit";
    @Column(name = "unit")
    private String unit;

    public static final String _failRaisesCorrective = "failRaisesCorrective";
    @Column(name = "fail_raises_corrective", nullable = false)
    private boolean failRaisesCorrective;

    public UUID getPlanId() {
        return planId;
    }

    public void setPlanId(UUID planId) {
        this.planId = planId;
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

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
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

    public static QueryBuilder<MaintenancePlanTask> query(EntityManager em) {
        return new QueryBuilder<>(em, MaintenancePlanTask.class);
    }
}
