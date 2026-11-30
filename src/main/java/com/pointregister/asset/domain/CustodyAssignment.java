package com.pointregister.asset.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * An asset held by a member: an ASSIGNMENT (kept until returned) or a CHECKOUT (a loan due back on {@code dueAt}).
 * Open until {@code returnedAt}; at most one open per asset.
 */
@Entity
@Table(name = "custody_assignment")
public class CustodyAssignment extends OrganisationRecord {
    public enum Kind { ASSIGNMENT, CHECKOUT }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _outAt = "outAt";
    @Column(name = "out_at", nullable = false)
    private OffsetDateTime outAt;

    public static final String _dueAt = "dueAt";
    @Column(name = "due_at")
    private OffsetDateTime dueAt;

    @Column(name = "out_event_id", nullable = false)
    private UUID outEventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "out_condition")
    private Asset.Condition outCondition;

    @Column(name = "out_note")
    private String outNote;

    @Column(name = "out_by_membership_id")
    private UUID outByMembershipId;

    @Column(name = "acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    public static final String _returnedAt = "returnedAt";
    @Column(name = "returned_at")
    private OffsetDateTime returnedAt;

    @Column(name = "return_event_id")
    private UUID returnEventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_condition")
    private Asset.Condition returnCondition;

    @Column(name = "return_note")
    private String returnNote;

    @Column(name = "returned_by_membership_id")
    private UUID returnedByMembershipId;

    /** When the overdue reminder went out; at most one per check-out. */
    @Column(name = "overdue_alerted_at")
    private java.time.OffsetDateTime overdueAlertedAt;

    public java.time.OffsetDateTime getOverdueAlertedAt() {
        return overdueAlertedAt;
    }

    public void setOverdueAlertedAt(java.time.OffsetDateTime overdueAlertedAt) {
        this.overdueAlertedAt = overdueAlertedAt;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public OffsetDateTime getOutAt() {
        return outAt;
    }

    public void setOutAt(OffsetDateTime outAt) {
        this.outAt = outAt;
    }

    public OffsetDateTime getDueAt() {
        return dueAt;
    }

    public void setDueAt(OffsetDateTime dueAt) {
        this.dueAt = dueAt;
    }

    public UUID getOutEventId() {
        return outEventId;
    }

    public void setOutEventId(UUID outEventId) {
        this.outEventId = outEventId;
    }

    public Asset.Condition getOutCondition() {
        return outCondition;
    }

    public void setOutCondition(Asset.Condition outCondition) {
        this.outCondition = outCondition;
    }

    public String getOutNote() {
        return outNote;
    }

    public void setOutNote(String outNote) {
        this.outNote = outNote;
    }

    public UUID getOutByMembershipId() {
        return outByMembershipId;
    }

    public void setOutByMembershipId(UUID outByMembershipId) {
        this.outByMembershipId = outByMembershipId;
    }

    public OffsetDateTime getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public void setAcknowledgedAt(OffsetDateTime acknowledgedAt) {
        this.acknowledgedAt = acknowledgedAt;
    }

    public OffsetDateTime getReturnedAt() {
        return returnedAt;
    }

    public void setReturnedAt(OffsetDateTime returnedAt) {
        this.returnedAt = returnedAt;
    }

    public UUID getReturnEventId() {
        return returnEventId;
    }

    public void setReturnEventId(UUID returnEventId) {
        this.returnEventId = returnEventId;
    }

    public Asset.Condition getReturnCondition() {
        return returnCondition;
    }

    public void setReturnCondition(Asset.Condition returnCondition) {
        this.returnCondition = returnCondition;
    }

    public String getReturnNote() {
        return returnNote;
    }

    public void setReturnNote(String returnNote) {
        this.returnNote = returnNote;
    }

    public UUID getReturnedByMembershipId() {
        return returnedByMembershipId;
    }

    public void setReturnedByMembershipId(UUID returnedByMembershipId) {
        this.returnedByMembershipId = returnedByMembershipId;
    }

    public static QueryBuilder<CustodyAssignment> query(EntityManager em) {
        return new QueryBuilder<>(em, CustodyAssignment.class);
    }
}
