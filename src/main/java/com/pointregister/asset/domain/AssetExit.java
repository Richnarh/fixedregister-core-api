package com.pointregister.asset.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** An asset leaving the register: requested with evidence, approved, then completed (the asset is disposed of). */
@Entity
@Table(name = "asset_exit")
public class AssetExit extends OrganisationRecord {
    public enum Type { SOLD, DONATED, SCRAPPED, DESTROYED, LOST, STOLEN, RETURNED_TO_LESSOR }

    public enum Status { PENDING_APPROVAL, COMPLETED, REJECTED, CANCELLED }

    public static final String _number = "number";
    @Column(name = "number", nullable = false, updatable = false)
    private String number;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _exitType = "exitType";
    @Enumerated(EnumType.STRING)
    @Column(name = "exit_type", nullable = false)
    private Type exitType;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING_APPROVAL;

    @Column(name = "reason", nullable = false)
    private String reason;

    public static final String _exitDate = "exitDate";
    @Column(name = "exit_date", nullable = false)
    private LocalDate exitDate;

    @Column(name = "proceeds")
    private BigDecimal proceeds;

    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    @Column(name = "counterparty")
    private String counterparty;

    @Column(name = "reference")
    private String reference;

    @Column(name = "book_value")
    private BigDecimal bookValue;

    public static final String _requestedByMembershipId = "requestedByMembershipId";
    @Column(name = "requested_by_membership_id", nullable = false)
    private UUID requestedByMembershipId;

    @Column(name = "request_event_id", nullable = false)
    private UUID requestEventId;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_note")
    private String decisionNote;

    @Column(name = "disposed_event_id")
    private UUID disposedEventId;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public Type getExitType() {
        return exitType;
    }

    public void setExitType(Type exitType) {
        this.exitType = exitType;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDate getExitDate() {
        return exitDate;
    }

    public void setExitDate(LocalDate exitDate) {
        this.exitDate = exitDate;
    }

    public BigDecimal getProceeds() {
        return proceeds;
    }

    public void setProceeds(BigDecimal proceeds) {
        this.proceeds = proceeds;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public void setCounterparty(String counterparty) {
        this.counterparty = counterparty;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public BigDecimal getBookValue() {
        return bookValue;
    }

    public void setBookValue(BigDecimal bookValue) {
        this.bookValue = bookValue;
    }

    public UUID getRequestedByMembershipId() {
        return requestedByMembershipId;
    }

    public void setRequestedByMembershipId(UUID requestedByMembershipId) {
        this.requestedByMembershipId = requestedByMembershipId;
    }

    public UUID getRequestEventId() {
        return requestEventId;
    }

    public void setRequestEventId(UUID requestEventId) {
        this.requestEventId = requestEventId;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(OffsetDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public void setDecisionNote(String decisionNote) {
        this.decisionNote = decisionNote;
    }

    public UUID getDisposedEventId() {
        return disposedEventId;
    }

    public void setDisposedEventId(UUID disposedEventId) {
        this.disposedEventId = disposedEventId;
    }

    public static QueryBuilder<AssetExit> query(EntityManager em) {
        return new QueryBuilder<>(em, AssetExit.class);
    }
}
