package com.pointregister.inspection.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An inspection's answer to one item, with its photos (V62). */
@Entity
@Table(name = "inspection_answer")
public class InspectionAnswer extends OrganisationRecord {
    public static final String _inspectionId = "inspectionId";
    @Column(name = "inspection_id", nullable = false)
    private UUID inspectionId;

    public static final String _itemKey = "itemKey";
    @Column(name = "item_key", nullable = false)
    private String itemKey;

    public static final String _value = "value";
    @Column(name = "value")
    private String value;

    public static final String _passed = "passed";
    @Column(name = "passed")
    private Boolean passed;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _mediaIds = "mediaIds";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "media_ids", columnDefinition = "jsonb", nullable = false)
    private String mediaIds = "[]";

    public static final String _answeredAt = "answeredAt";
    @Column(name = "answered_at", nullable = false)
    private OffsetDateTime answeredAt;

    public static final String _answeredByMembershipId = "answeredByMembershipId";
    @Column(name = "answered_by_membership_id")
    private UUID answeredByMembershipId;

    public UUID getInspectionId() {
        return inspectionId;
    }

    public void setInspectionId(UUID inspectionId) {
        this.inspectionId = inspectionId;
    }

    public String getItemKey() {
        return itemKey;
    }

    public void setItemKey(String itemKey) {
        this.itemKey = itemKey;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public Boolean getPassed() {
        return passed;
    }

    public void setPassed(Boolean passed) {
        this.passed = passed;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getMediaIds() {
        return mediaIds;
    }

    public void setMediaIds(String mediaIds) {
        this.mediaIds = mediaIds;
    }

    public OffsetDateTime getAnsweredAt() {
        return answeredAt;
    }

    public void setAnsweredAt(OffsetDateTime answeredAt) {
        this.answeredAt = answeredAt;
    }

    public UUID getAnsweredByMembershipId() {
        return answeredByMembershipId;
    }

    public void setAnsweredByMembershipId(UUID answeredByMembershipId) {
        this.answeredByMembershipId = answeredByMembershipId;
    }

    public static QueryBuilder<InspectionAnswer> query(EntityManager em) {
        return new QueryBuilder<>(em, InspectionAnswer.class);
    }
}
