package com.pointregister.notification.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A notice to one member: shown in the bell, and sent by email or text when their choices say so. */
@Entity
@Table(name = "notification")
public class Notification extends OrganisationRecord {
    public enum Urgency { CRITICAL, HIGH, NORMAL, LOW }

    public static final String _recipientMembershipId = "recipientMembershipId";
    @Column(name = "recipient_membership_id")
    private UUID recipientMembershipId;

    public static final String _typeKey = "typeKey";
    @Column(name = "type_key")
    private String typeKey;

    public static final String _urgency = "urgency";
    @Enumerated(EnumType.STRING)
    @Column(name = "urgency")
    private Urgency urgency;

    public static final String _title = "title";
    @Column(name = "title")
    private String title;

    public static final String _body = "body";
    @Column(name = "body")
    private String body;

    public static final String _entityType = "entityType";
    @Column(name = "entity_type")
    private String entityType;

    public static final String _entityId = "entityId";
    @Column(name = "entity_id")
    private UUID entityId;

    public static final String _link = "link";
    @Column(name = "link")
    private String link;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id")
    private UUID branchId;

    public static final String _dedupeKey = "dedupeKey";
    @Column(name = "dedupe_key")
    private String dedupeKey;

    public static final String _readAt = "readAt";
    @Column(name = "read_at")
    private OffsetDateTime readAt;

    public static final String _digestPending = "digestPending";
    @Column(name = "digest_pending")
    private boolean digestPending;

    public UUID getRecipientMembershipId() {
        return recipientMembershipId;
    }

    public void setRecipientMembershipId(UUID recipientMembershipId) {
        this.recipientMembershipId = recipientMembershipId;
    }

    public String getTypeKey() {
        return typeKey;
    }

    public void setTypeKey(String typeKey) {
        this.typeKey = typeKey;
    }

    public Urgency getUrgency() {
        return urgency;
    }

    public void setUrgency(Urgency urgency) {
        this.urgency = urgency;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getEntityType() {
        return entityType;
    }

    public void setEntityType(String entityType) {
        this.entityType = entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public void setEntityId(UUID entityId) {
        this.entityId = entityId;
    }

    public String getLink() {
        return link;
    }

    public void setLink(String link) {
        this.link = link;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public void setDedupeKey(String dedupeKey) {
        this.dedupeKey = dedupeKey;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(OffsetDateTime readAt) {
        this.readAt = readAt;
    }

    public boolean isDigestPending() {
        return digestPending;
    }

    public void setDigestPending(boolean digestPending) {
        this.digestPending = digestPending;
    }

    public static QueryBuilder<Notification> query(EntityManager em) {
        return new QueryBuilder<>(em, Notification.class);
    }
}
