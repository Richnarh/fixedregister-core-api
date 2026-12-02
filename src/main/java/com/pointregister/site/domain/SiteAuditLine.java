package com.pointregister.site.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** One placed asset of an audit: found or not, and its inspection (V64). */
@Entity
@Table(name = "site_audit_line")
public class SiteAuditLine extends OrganisationRecord {
    public static final String _auditId = "auditId";
    @Column(name = "audit_id", nullable = false)
    private UUID auditId;

    public static final String _placementId = "placementId";
    @Column(name = "placement_id", nullable = false)
    private UUID placementId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _found = "found";
    @Column(name = "found", nullable = false)
    private boolean found;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _inspectionId = "inspectionId";
    @Column(name = "inspection_id")
    private UUID inspectionId;

    public UUID getAuditId() {
        return auditId;
    }

    public void setAuditId(UUID auditId) {
        this.auditId = auditId;
    }

    public UUID getPlacementId() {
        return placementId;
    }

    public void setPlacementId(UUID placementId) {
        this.placementId = placementId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public boolean isFound() {
        return found;
    }

    public void setFound(boolean found) {
        this.found = found;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public UUID getInspectionId() {
        return inspectionId;
    }

    public void setInspectionId(UUID inspectionId) {
        this.inspectionId = inspectionId;
    }

    public static QueryBuilder<SiteAuditLine> query(EntityManager em) {
        return new QueryBuilder<>(em, SiteAuditLine.class);
    }
}
