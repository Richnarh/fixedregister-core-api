package com.pointregister.site.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A field audit of a site: which of its placed assets were found (V64). */
@Entity
@Table(name = "site_audit")
public class SiteAudit extends OrganisationRecord {
    public static final String _siteId = "siteId";
    @Column(name = "site_id", nullable = false)
    private UUID siteId;

    public static final String _auditedAt = "auditedAt";
    @Column(name = "audited_at", nullable = false)
    private OffsetDateTime auditedAt;

    public static final String _auditorMembershipId = "auditorMembershipId";
    @Column(name = "auditor_membership_id")
    private UUID auditorMembershipId;

    public static final String _lat = "lat";
    @Column(name = "lat")
    private BigDecimal lat;

    public static final String _lng = "lng";
    @Column(name = "lng")
    private BigDecimal lng;

    public static final String _found = "found";
    @Column(name = "found", nullable = false)
    private int found;

    public static final String _missing = "missing";
    @Column(name = "missing", nullable = false)
    private int missing;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getSiteId() {
        return siteId;
    }

    public void setSiteId(UUID siteId) {
        this.siteId = siteId;
    }

    public OffsetDateTime getAuditedAt() {
        return auditedAt;
    }

    public void setAuditedAt(OffsetDateTime auditedAt) {
        this.auditedAt = auditedAt;
    }

    public UUID getAuditorMembershipId() {
        return auditorMembershipId;
    }

    public void setAuditorMembershipId(UUID auditorMembershipId) {
        this.auditorMembershipId = auditorMembershipId;
    }

    public BigDecimal getLat() {
        return lat;
    }

    public void setLat(BigDecimal lat) {
        this.lat = lat;
    }

    public BigDecimal getLng() {
        return lng;
    }

    public void setLng(BigDecimal lng) {
        this.lng = lng;
    }

    public int getFound() {
        return found;
    }

    public void setFound(int found) {
        this.found = found;
    }

    public int getMissing() {
        return missing;
    }

    public void setMissing(int missing) {
        this.missing = missing;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<SiteAudit> query(EntityManager em) {
        return new QueryBuilder<>(em, SiteAudit.class);
    }
}
