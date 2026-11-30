package com.pointregister.organisation.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A document an organisation submits to be verified (registration certificate, TIN, ...), reviewed by the platform. */
@Entity
@Table(name = "verification_document")
public class VerificationDocument extends OrganisationRecord {
    public enum Decision { APPROVED, REJECTED }

    public static final String _storageKey = "storageKey";
    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "type", nullable = false)
    private String type;

    public static final String _submittedAt = "submittedAt";
    @Column(name = "submitted_at", nullable = false)
    private OffsetDateTime submittedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "decision")
    private Decision decision;

    @Column(name = "note")
    private String note;

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public OffsetDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(OffsetDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public UUID getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(UUID reviewedBy) {
        this.reviewedBy = reviewedBy;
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

    public static QueryBuilder<VerificationDocument> query(EntityManager em) {
        return new QueryBuilder<>(em, VerificationDocument.class);
    }
}
