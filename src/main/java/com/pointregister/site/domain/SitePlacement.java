package com.pointregister.site.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** An asset placed at a site, until it is recovered or written off as lost (V64). */
@Entity
@Table(name = "site_placement")
public class SitePlacement extends OrganisationRecord {
    public enum Status { PLACED, RECOVERY_REQUESTED, RECOVERED, LOST }

    public static final String _siteId = "siteId";
    @Column(name = "site_id", nullable = false)
    private UUID siteId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PLACED;

    public static final String _agreementRef = "agreementRef";
    @Column(name = "agreement_ref")
    private String agreementRef;

    public static final String _deposit = "deposit";
    @Column(name = "deposit")
    private BigDecimal deposit;

    public static final String _placedAt = "placedAt";
    @Column(name = "placed_at", nullable = false)
    private OffsetDateTime placedAt;

    public static final String _placedByMembershipId = "placedByMembershipId";
    @Column(name = "placed_by_membership_id")
    private UUID placedByMembershipId;

    public static final String _recoveryReason = "recoveryReason";
    @Column(name = "recovery_reason")
    private String recoveryReason;

    public static final String _recoveryDue = "recoveryDue";
    @Column(name = "recovery_due")
    private LocalDate recoveryDue;

    public static final String _closedAt = "closedAt";
    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public static final String _closedByMembershipId = "closedByMembershipId";
    @Column(name = "closed_by_membership_id")
    private UUID closedByMembershipId;

    public static final String _outcomeNote = "outcomeNote";
    @Column(name = "outcome_note")
    private String outcomeNote;

    public static final String _lastAuditAt = "lastAuditAt";
    @Column(name = "last_audit_at")
    private OffsetDateTime lastAuditAt;

    public static final String _lastFound = "lastFound";
    @Column(name = "last_found")
    private Boolean lastFound;

    public UUID getSiteId() {
        return siteId;
    }

    public void setSiteId(UUID siteId) {
        this.siteId = siteId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getAgreementRef() {
        return agreementRef;
    }

    public void setAgreementRef(String agreementRef) {
        this.agreementRef = agreementRef;
    }

    public BigDecimal getDeposit() {
        return deposit;
    }

    public void setDeposit(BigDecimal deposit) {
        this.deposit = deposit;
    }

    public OffsetDateTime getPlacedAt() {
        return placedAt;
    }

    public void setPlacedAt(OffsetDateTime placedAt) {
        this.placedAt = placedAt;
    }

    public UUID getPlacedByMembershipId() {
        return placedByMembershipId;
    }

    public void setPlacedByMembershipId(UUID placedByMembershipId) {
        this.placedByMembershipId = placedByMembershipId;
    }

    public String getRecoveryReason() {
        return recoveryReason;
    }

    public void setRecoveryReason(String recoveryReason) {
        this.recoveryReason = recoveryReason;
    }

    public LocalDate getRecoveryDue() {
        return recoveryDue;
    }

    public void setRecoveryDue(LocalDate recoveryDue) {
        this.recoveryDue = recoveryDue;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public UUID getClosedByMembershipId() {
        return closedByMembershipId;
    }

    public void setClosedByMembershipId(UUID closedByMembershipId) {
        this.closedByMembershipId = closedByMembershipId;
    }

    public String getOutcomeNote() {
        return outcomeNote;
    }

    public void setOutcomeNote(String outcomeNote) {
        this.outcomeNote = outcomeNote;
    }

    public OffsetDateTime getLastAuditAt() {
        return lastAuditAt;
    }

    public void setLastAuditAt(OffsetDateTime lastAuditAt) {
        this.lastAuditAt = lastAuditAt;
    }

    public Boolean getLastFound() {
        return lastFound;
    }

    public void setLastFound(Boolean lastFound) {
        this.lastFound = lastFound;
    }

    public static QueryBuilder<SitePlacement> query(EntityManager em) {
        return new QueryBuilder<>(em, SitePlacement.class);
    }
}
