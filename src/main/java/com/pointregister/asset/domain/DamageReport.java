package com.pointregister.asset.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Damage to an asset: cause, severity, estimate and who is responsible; OPEN until resolved. */
@Entity
@Table(name = "damage_report")
public class DamageReport extends OrganisationRecord {
    public enum Cause { ACCIDENT, MISUSE, WEAR, WEATHER, FIRE, WATER, ELECTRICAL, VANDALISM, THEFT_ATTEMPT, IN_TRANSIT, OTHER }

    public enum Severity { MINOR, MODERATE, MAJOR, TOTAL_LOSS }

    public enum Status { OPEN, RESOLVED }

    public enum Resolution { REPAIRED, CLAIMED, WRITTEN_OFF, NO_ACTION }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    public static final String _occurredOn = "occurredOn";
    @Column(name = "occurred_on", nullable = false)
    private LocalDate occurredOn;

    public static final String _cause = "cause";
    @Enumerated(EnumType.STRING)
    @Column(name = "cause", nullable = false)
    private Cause cause;

    public static final String _severity = "severity";
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false)
    private Severity severity;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "cost_estimate")
    private BigDecimal costEstimate;

    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    @Column(name = "responsible_membership_id")
    private UUID responsibleMembershipId;

    @Column(name = "responsible_name")
    private String responsibleName;

    @Column(name = "insurance_reference")
    private String insuranceReference;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution")
    private Resolution resolution;

    @Column(name = "resolution_note")
    private String resolutionNote;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Column(name = "resolved_event_id")
    private UUID resolvedEventId;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public void setEventId(UUID eventId) {
        this.eventId = eventId;
    }

    public LocalDate getOccurredOn() {
        return occurredOn;
    }

    public void setOccurredOn(LocalDate occurredOn) {
        this.occurredOn = occurredOn;
    }

    public Cause getCause() {
        return cause;
    }

    public void setCause(Cause cause) {
        this.cause = cause;
    }

    public Severity getSeverity() {
        return severity;
    }

    public void setSeverity(Severity severity) {
        this.severity = severity;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getCostEstimate() {
        return costEstimate;
    }

    public void setCostEstimate(BigDecimal costEstimate) {
        this.costEstimate = costEstimate;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public UUID getResponsibleMembershipId() {
        return responsibleMembershipId;
    }

    public void setResponsibleMembershipId(UUID responsibleMembershipId) {
        this.responsibleMembershipId = responsibleMembershipId;
    }

    public String getResponsibleName() {
        return responsibleName;
    }

    public void setResponsibleName(String responsibleName) {
        this.responsibleName = responsibleName;
    }

    public String getInsuranceReference() {
        return insuranceReference;
    }

    public void setInsuranceReference(String insuranceReference) {
        this.insuranceReference = insuranceReference;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Resolution getResolution() {
        return resolution;
    }

    public void setResolution(Resolution resolution) {
        this.resolution = resolution;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }

    public void setResolutionNote(String resolutionNote) {
        this.resolutionNote = resolutionNote;
    }

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(OffsetDateTime resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public UUID getResolvedEventId() {
        return resolvedEventId;
    }

    public void setResolvedEventId(UUID resolvedEventId) {
        this.resolvedEventId = resolvedEventId;
    }

    public static QueryBuilder<DamageReport> query(EntityManager em) {
        return new QueryBuilder<>(em, DamageReport.class);
    }
}
