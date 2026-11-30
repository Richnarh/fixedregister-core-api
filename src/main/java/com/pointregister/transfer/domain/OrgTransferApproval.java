package com.pointregister.transfer.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A decision on a transfer: a sender's approval or decline, or the receiver's acceptance, rejection or request for changes. */
@Entity
@Table(name = "org_transfer_approval")
public class OrgTransferApproval extends BaseModel {
    public enum Side { SENDER, RECEIVER }

    public enum Decision { APPROVED, DECLINED, ACCEPTED, REJECTED, CHANGES_REQUESTED }

    public static final String _transferId = "transferId";
    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    public static final String _side = "side";
    @Enumerated(EnumType.STRING)
    @Column(name = "side", nullable = false)
    private Side side;

    public static final String _round = "round";
    @Column(name = "round", nullable = false)
    private int round = 1;

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    public static final String _memberName = "memberName";
    @Column(name = "member_name")
    private String memberName;

    public static final String _decision = "decision";
    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false)
    private Decision decision;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _decidedAt = "decidedAt";
    @Column(name = "decided_at", nullable = false)
    private OffsetDateTime decidedAt;

    public UUID getTransferId() {
        return transferId;
    }

    public void setTransferId(UUID transferId) {
        this.transferId = transferId;
    }

    public Side getSide() {
        return side;
    }

    public void setSide(Side side) {
        this.side = side;
    }

    public int getRound() {
        return round;
    }

    public void setRound(int round) {
        this.round = round;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getMemberName() {
        return memberName;
    }

    public void setMemberName(String memberName) {
        this.memberName = memberName;
    }

    public Decision getDecision() {
        return decision;
    }

    public void setDecision(Decision decision) {
        this.decision = decision;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(OffsetDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public static QueryBuilder<OrgTransferApproval> query(EntityManager em) {
        return new QueryBuilder<>(em, OrgTransferApproval.class);
    }
}
