package com.pointregister.realestate.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A property document in the vault: its file, type, reference and expiry. */
@Entity
@Table(name = "re_document")
public class ReDocument extends OrganisationRecord {
    public enum DocType { TITLE_DEED, SITE_PLAN, BUILDING_PERMIT, LEASE_AGREEMENT, INSURANCE, FIRE_CERTIFICATE, VALUATION, SURVEY, TAX_RECEIPT, OTHER }

    public static final String _locationId = "locationId";
    @Column(name = "location_id", nullable = false)
    private UUID locationId;

    public static final String _docType = "docType";
    @Enumerated(EnumType.STRING)
    @Column(name = "doc_type", nullable = false)
    private DocType docType;

    public static final String _title = "title";
    @Column(name = "title", nullable = false)
    private String title;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _issuedOn = "issuedOn";
    @Column(name = "issued_on")
    private LocalDate issuedOn;

    public static final String _expiresOn = "expiresOn";
    @Column(name = "expires_on")
    private LocalDate expiresOn;

    public static final String _mediaId = "mediaId";
    @Column(name = "media_id", nullable = false)
    private UUID mediaId;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public static final String _alertedFor = "alertedFor";
    @Column(name = "alerted_for")
    private LocalDate alertedFor;

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public DocType getDocType() {
        return docType;
    }

    public void setDocType(DocType docType) {
        this.docType = docType;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public LocalDate getIssuedOn() {
        return issuedOn;
    }

    public void setIssuedOn(LocalDate issuedOn) {
        this.issuedOn = issuedOn;
    }

    public LocalDate getExpiresOn() {
        return expiresOn;
    }

    public void setExpiresOn(LocalDate expiresOn) {
        this.expiresOn = expiresOn;
    }

    public UUID getMediaId() {
        return mediaId;
    }

    public void setMediaId(UUID mediaId) {
        this.mediaId = mediaId;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public LocalDate getAlertedFor() {
        return alertedFor;
    }

    public void setAlertedFor(LocalDate alertedFor) {
        this.alertedFor = alertedFor;
    }

    public static QueryBuilder<ReDocument> query(EntityManager em) {
        return new QueryBuilder<>(em, ReDocument.class);
    }
}
