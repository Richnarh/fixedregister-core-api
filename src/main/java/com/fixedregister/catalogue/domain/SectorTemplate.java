package com.fixedregister.catalogue.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** One version of a sector's template; exactly one per sector is current. */
@Entity
@Table(name = "sector_template")
public class SectorTemplate extends BaseModel {
    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _templateVersion = "templateVersion";
    @Column(name = "template_version", nullable = false)
    private int templateVersion;

    public static final String _current = "current";
    @Column(name = "is_current", nullable = false)
    private boolean current;

    public static final String _publishedAt = "publishedAt";
    @Column(name = "published_at", nullable = false)
    private java.time.OffsetDateTime publishedAt;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public int getTemplateVersion() {
        return templateVersion;
    }

    public void setTemplateVersion(int templateVersion) {
        this.templateVersion = templateVersion;
    }

    public boolean isCurrent() {
        return current;
    }

    public void setCurrent(boolean current) {
        this.current = current;
    }

    public java.time.OffsetDateTime getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(java.time.OffsetDateTime publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public static QueryBuilder<SectorTemplate> query(EntityManager em) {
        return new QueryBuilder<>(em, SectorTemplate.class);
    }
}
