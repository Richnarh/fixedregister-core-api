package com.pointregister.catalogue.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A sector the organisation has enabled, with the template version it was set up from. */
@Entity
@Table(name = "organisation_sector")
public class OrganisationSector extends OrganisationRecord {
    public enum Status { TRIAL, ACTIVE, SUSPENDED, CANCELLED }

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _templateId = "templateId";
    @Column(name = "template_id", nullable = false)
    private UUID templateId;

    public static final String _plan = "plan";
    @Column(name = "plan", nullable = false)
    private String plan;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    public static final String _trialEndsAt = "trialEndsAt";
    @Column(name = "trial_ends_at")
    private java.time.OffsetDateTime trialEndsAt;

    public static final String _enabledAt = "enabledAt";
    @Column(name = "enabled_at", nullable = false)
    private java.time.OffsetDateTime enabledAt;

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    /** The template version the organisation chose not to take (V57); the offer returns with the next one. */
    @Column(name = "skipped_version")
    private Integer skippedVersion;

    public Integer getSkippedVersion() {
        return skippedVersion;
    }

    public void setSkippedVersion(Integer skippedVersion) {
        this.skippedVersion = skippedVersion;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public void setTemplateId(UUID templateId) {
        this.templateId = templateId;
    }

    public String getPlan() {
        return plan;
    }

    public void setPlan(String plan) {
        this.plan = plan;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public java.time.OffsetDateTime getTrialEndsAt() {
        return trialEndsAt;
    }

    public void setTrialEndsAt(java.time.OffsetDateTime trialEndsAt) {
        this.trialEndsAt = trialEndsAt;
    }

    public java.time.OffsetDateTime getEnabledAt() {
        return enabledAt;
    }

    public void setEnabledAt(java.time.OffsetDateTime enabledAt) {
        this.enabledAt = enabledAt;
    }

    public static QueryBuilder<OrganisationSector> query(EntityManager em) {
        return new QueryBuilder<>(em, OrganisationSector.class);
    }
}
