package com.pointregister.approval.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Who approves what: a request of the subject (and kind, when set) worth at least {@code minValue} needs a step at
 * {@code level}, decided by a member with {@code approverRole}, or, when that is null, any member whose role holds the
 * subject's approve permission.
 */
@Entity
@Table(name = "approval_rule")
public class ApprovalRule extends OrganisationRecord {
    public enum Subject { MOVEMENT, EXIT, WORK_ORDER, DISPOSAL }

    public static final String _subjectType = "subjectType";
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false)
    private Subject subjectType;

    public static final String _subjectKind = "subjectKind";
    @Column(name = "subject_kind")
    private String subjectKind;

    @Column(name = "min_value", nullable = false)
    private BigDecimal minValue = BigDecimal.ZERO;

    public static final String _level = "level";
    @Column(name = "level", nullable = false)
    private int level = 1;

    @Column(name = "approver_role")
    private String approverRole;

    @Column(name = "description")
    private String description;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public Subject getSubjectType() {
        return subjectType;
    }

    public void setSubjectType(Subject subjectType) {
        this.subjectType = subjectType;
    }

    public String getSubjectKind() {
        return subjectKind;
    }

    public void setSubjectKind(String subjectKind) {
        this.subjectKind = subjectKind;
    }

    public BigDecimal getMinValue() {
        return minValue;
    }

    public void setMinValue(BigDecimal minValue) {
        this.minValue = minValue;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public String getApproverRole() {
        return approverRole;
    }

    public void setApproverRole(String approverRole) {
        this.approverRole = approverRole;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<ApprovalRule> query(EntityManager em) {
        return new QueryBuilder<>(em, ApprovalRule.class);
    }
}
