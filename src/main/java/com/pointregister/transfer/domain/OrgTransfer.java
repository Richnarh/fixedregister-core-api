package com.pointregister.transfer.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A transfer of assets from one organisation (the sender) to another (the receiver). Two-sided: row-level security shows it to the sender always and to the receiver once it was sent (V41); it has no organisation_id. */
@Entity
@Table(name = "org_transfer")
public class OrgTransfer extends BaseModel {
    public enum Status {
        DRAFT, PENDING_SENDER_APPROVAL, PENDING_RECEIVER, CHANGES_REQUESTED, ACCEPTED, IN_TRANSIT, COMPLETED, REJECTED,
        CANCELLED, EXPIRED
    }

    public enum Reason { SALE, DONATION, LEASE_END, GROUP_RESTRUCTURE, PROJECT_HANDOVER, OTHER }

    /** SCAN: ownership changes when the receiver scans the assets in; IMMEDIATE: on acceptance (assets already there). */
    public enum HandoverMode { SCAN, IMMEDIATE }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _senderOrgId = "senderOrgId";
    @Column(name = "sender_org_id", nullable = false)
    private UUID senderOrgId;

    public static final String _receiverOrgId = "receiverOrgId";
    @Column(name = "receiver_org_id", nullable = false)
    private UUID receiverOrgId;

    public static final String _senderOrgName = "senderOrgName";
    @Column(name = "sender_org_name", nullable = false)
    private String senderOrgName;

    public static final String _senderOrgCode = "senderOrgCode";
    @Column(name = "sender_org_code", nullable = false)
    private String senderOrgCode;

    public static final String _receiverOrgName = "receiverOrgName";
    @Column(name = "receiver_org_name", nullable = false)
    private String receiverOrgName;

    public static final String _receiverOrgCode = "receiverOrgCode";
    @Column(name = "receiver_org_code", nullable = false)
    private String receiverOrgCode;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.DRAFT;

    public static final String _reason = "reason";
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false)
    private Reason reason;

    public static final String _reasonNote = "reasonNote";
    @Column(name = "reason_note")
    private String reasonNote;

    public static final String _handoverMode = "handoverMode";
    @Enumerated(EnumType.STRING)
    @Column(name = "handover_mode", nullable = false)
    private HandoverMode handoverMode = HandoverMode.SCAN;

    public static final String _price = "price";
    @Column(name = "price")
    private BigDecimal price;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _terms = "terms";
    @Column(name = "terms")
    private String terms;

    public static final String _noteToReceiver = "noteToReceiver";
    @Column(name = "note_to_receiver")
    private String noteToReceiver;

    public static final String _receiverNote = "receiverNote";
    @Column(name = "receiver_note")
    private String receiverNote;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    public static final String _submittedAt = "submittedAt";
    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;

    public static final String _sentAt = "sentAt";
    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    public static final String _acceptedAt = "acceptedAt";
    @Column(name = "accepted_at")
    private OffsetDateTime acceptedAt;

    public static final String _completedAt = "completedAt";
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public static final String _closedAt = "closedAt";
    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public static final String _cancelledReason = "cancelledReason";
    @Column(name = "cancelled_reason")
    private String cancelledReason;

    public static final String _publicCode = "publicCode";
    @Column(name = "public_code")
    private String publicCode;

    public static final String _senderBranchId = "senderBranchId";
    @Column(name = "sender_branch_id", nullable = false)
    private UUID senderBranchId;

    public static final String _receiverBranchId = "receiverBranchId";
    @Column(name = "receiver_branch_id")
    private UUID receiverBranchId;

    public static final String _createdByMembershipId = "createdByMembershipId";
    @Column(name = "created_by_membership_id", nullable = false)
    private UUID createdByMembershipId;

    public static final String _acceptedByMembershipId = "acceptedByMembershipId";
    @Column(name = "accepted_by_membership_id")
    private UUID acceptedByMembershipId;

    public static final String _movementId = "movementId";
    @Column(name = "movement_id")
    private UUID movementId;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public UUID getSenderOrgId() {
        return senderOrgId;
    }

    public void setSenderOrgId(UUID senderOrgId) {
        this.senderOrgId = senderOrgId;
    }

    public UUID getReceiverOrgId() {
        return receiverOrgId;
    }

    public void setReceiverOrgId(UUID receiverOrgId) {
        this.receiverOrgId = receiverOrgId;
    }

    public String getSenderOrgName() {
        return senderOrgName;
    }

    public void setSenderOrgName(String senderOrgName) {
        this.senderOrgName = senderOrgName;
    }

    public String getSenderOrgCode() {
        return senderOrgCode;
    }

    public void setSenderOrgCode(String senderOrgCode) {
        this.senderOrgCode = senderOrgCode;
    }

    public String getReceiverOrgName() {
        return receiverOrgName;
    }

    public void setReceiverOrgName(String receiverOrgName) {
        this.receiverOrgName = receiverOrgName;
    }

    public String getReceiverOrgCode() {
        return receiverOrgCode;
    }

    public void setReceiverOrgCode(String receiverOrgCode) {
        this.receiverOrgCode = receiverOrgCode;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Reason getReason() {
        return reason;
    }

    public void setReason(Reason reason) {
        this.reason = reason;
    }

    public String getReasonNote() {
        return reasonNote;
    }

    public void setReasonNote(String reasonNote) {
        this.reasonNote = reasonNote;
    }

    public HandoverMode getHandoverMode() {
        return handoverMode;
    }

    public void setHandoverMode(HandoverMode handoverMode) {
        this.handoverMode = handoverMode;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getTerms() {
        return terms;
    }

    public void setTerms(String terms) {
        this.terms = terms;
    }

    public String getNoteToReceiver() {
        return noteToReceiver;
    }

    public void setNoteToReceiver(String noteToReceiver) {
        this.noteToReceiver = noteToReceiver;
    }

    public String getReceiverNote() {
        return receiverNote;
    }

    public void setReceiverNote(String receiverNote) {
        this.receiverNote = receiverNote;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(OffsetDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public OffsetDateTime getSentAt() {
        return sentAt;
    }

    public void setSentAt(OffsetDateTime sentAt) {
        this.sentAt = sentAt;
    }

    public OffsetDateTime getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(OffsetDateTime acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public String getCancelledReason() {
        return cancelledReason;
    }

    public void setCancelledReason(String cancelledReason) {
        this.cancelledReason = cancelledReason;
    }

    public String getPublicCode() {
        return publicCode;
    }

    public void setPublicCode(String publicCode) {
        this.publicCode = publicCode;
    }

    public UUID getSenderBranchId() {
        return senderBranchId;
    }

    public void setSenderBranchId(UUID senderBranchId) {
        this.senderBranchId = senderBranchId;
    }

    public UUID getReceiverBranchId() {
        return receiverBranchId;
    }

    public void setReceiverBranchId(UUID receiverBranchId) {
        this.receiverBranchId = receiverBranchId;
    }

    public UUID getCreatedByMembershipId() {
        return createdByMembershipId;
    }

    public void setCreatedByMembershipId(UUID createdByMembershipId) {
        this.createdByMembershipId = createdByMembershipId;
    }

    public UUID getAcceptedByMembershipId() {
        return acceptedByMembershipId;
    }

    public void setAcceptedByMembershipId(UUID acceptedByMembershipId) {
        this.acceptedByMembershipId = acceptedByMembershipId;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public static QueryBuilder<OrgTransfer> query(EntityManager em) {
        return new QueryBuilder<>(em, OrgTransfer.class);
    }
}
