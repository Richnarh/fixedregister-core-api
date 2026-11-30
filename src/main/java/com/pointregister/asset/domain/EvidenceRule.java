package com.pointregister.asset.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** The evidence an event of the asset ledger needs: at least minCount locked files (of a kind, or any). */
@Entity
@Table(name = "evidence_rule")
public class EvidenceRule extends OrganisationRecord {
    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _eventType = "eventType";
    @Column(name = "event_type", nullable = false)
    private String eventType;

    /** PHOTO, VIDEO or DOCUMENT; null for any kind. */
    @Column(name = "media_kind")
    private String mediaKind;

    @Column(name = "min_count", nullable = false)
    private int minCount = 1;

    @Column(name = "description")
    private String description;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getMediaKind() {
        return mediaKind;
    }

    public void setMediaKind(String mediaKind) {
        this.mediaKind = mediaKind;
    }

    public int getMinCount() {
        return minCount;
    }

    public void setMinCount(int minCount) {
        this.minCount = minCount;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<EvidenceRule> query(EntityManager em) {
        return new QueryBuilder<>(em, EvidenceRule.class);
    }
}
