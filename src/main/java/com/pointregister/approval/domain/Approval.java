package com.pointregister.approval.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One step of one request (a movement or an exit): pending until a member decides it. */
@Entity
@Table(name = "approval")
public class Approval extends OrganisationRecord {
    public enum Status { PENDING, APPROVED, REJECTED, CANCELLED }

    public static final String _subjectType = "subjectType";
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false)
    private ApprovalRule.Subject subjectType;

    public static final String _subjectId = "subjectId";
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(name = "rule_id")
    private UUID ruleId;

    public static final String _level = "level";
    @Column(name = "level", nullable = false)
    private int level;

    public static final String _approverRole = "approverRole";
    @Column(name = "approver_role")
    private String approverRole;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING;

    @Column(name = "requested_by_membership_id", nullable = false)
    private UUID requestedByMembershipId;

    @Column(name = "decided_by_membership_id")
    private UUID decidedByMembershipId;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "note")
    private String note;

    public ApprovalRule.Subject getSubjectType() {
        return subjectType;
    }

    public void setSubjectType(ApprovalRule.Subject subjectType) {
        this.subjectType = subjectType;
    }

    public UUID getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(UUID subjectId) {
        this.subjectId = subjectId;
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public void setRuleId(UUID ruleId) {
        this.ruleId = ruleId;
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

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public UUID getRequestedByMembershipId() {
        return requestedByMembershipId;
    }

    public void setRequestedByMembershipId(UUID requestedByMembershipId) {
        this.requestedByMembershipId = requestedByMembershipId;
    }

    public UUID getDecidedByMembershipId() {
        return decidedByMembershipId;
    }

    public void setDecidedByMembershipId(UUID decidedByMembershipId) {
        this.decidedByMembershipId = decidedByMembershipId;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(OffsetDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<Approval> query(EntityManager em) {
        return new QueryBuilder<>(em, Approval.class);
    }
}
