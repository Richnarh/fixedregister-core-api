package com.pointregister.inspection.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** One inspection of an asset, a location or a map feature against a checklist, its answers and result (V62). */
@Entity
@Table(name = "inspection")
public class Inspection extends OrganisationRecord {
    public enum SubjectType { ASSET, LOCATION, FEATURE }

    public enum Status { IN_PROGRESS, COMPLETED, CANCELLED }

    public enum Result { PASS, FAIL }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _templateId = "templateId";
    @Column(name = "template_id", nullable = false)
    private UUID templateId;

    public static final String _templateName = "templateName";
    @Column(name = "template_name", nullable = false)
    private String templateName;

    public static final String _kind = "kind";
    @Column(name = "kind", nullable = false)
    private String kind;

    public static final String _items = "items";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "items", columnDefinition = "jsonb", nullable = false)
    private String items;

    public static final String _subjectType = "subjectType";
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false)
    private SubjectType subjectType;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _locationId = "locationId";
    @Column(name = "location_id")
    private UUID locationId;

    public static final String _featureId = "featureId";
    @Column(name = "feature_id")
    private UUID featureId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _contextType = "contextType";
    @Column(name = "context_type")
    private String contextType;

    public static final String _contextId = "contextId";
    @Column(name = "context_id")
    private UUID contextId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.IN_PROGRESS;

    public static final String _result = "result";
    @Enumerated(EnumType.STRING)
    @Column(name = "result")
    private Result result;

    public static final String _passed = "passed";
    @Column(name = "passed", nullable = false)
    private int passed;

    public static final String _failed = "failed";
    @Column(name = "failed", nullable = false)
    private int failed;

    public static final String _faultsRaised = "faultsRaised";
    @Column(name = "faults_raised", nullable = false)
    private int faultsRaised;

    public static final String _inspectorMembershipId = "inspectorMembershipId";
    @Column(name = "inspector_membership_id")
    private UUID inspectorMembershipId;

    public static final String _startedAt = "startedAt";
    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    public static final String _completedAt = "completedAt";
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public static final String _lat = "lat";
    @Column(name = "lat")
    private BigDecimal lat;

    public static final String _lng = "lng";
    @Column(name = "lng")
    private BigDecimal lng;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public void setTemplateId(UUID templateId) {
        this.templateId = templateId;
    }

    public String getTemplateName() {
        return templateName;
    }

    public void setTemplateName(String templateName) {
        this.templateName = templateName;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getItems() {
        return items;
    }

    public void setItems(String items) {
        this.items = items;
    }

    public SubjectType getSubjectType() {
        return subjectType;
    }

    public void setSubjectType(SubjectType subjectType) {
        this.subjectType = subjectType;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public UUID getFeatureId() {
        return featureId;
    }

    public void setFeatureId(UUID featureId) {
        this.featureId = featureId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public String getContextType() {
        return contextType;
    }

    public void setContextType(String contextType) {
        this.contextType = contextType;
    }

    public UUID getContextId() {
        return contextId;
    }

    public void setContextId(UUID contextId) {
        this.contextId = contextId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }

    public int getPassed() {
        return passed;
    }

    public void setPassed(int passed) {
        this.passed = passed;
    }

    public int getFailed() {
        return failed;
    }

    public void setFailed(int failed) {
        this.failed = failed;
    }

    public int getFaultsRaised() {
        return faultsRaised;
    }

    public void setFaultsRaised(int faultsRaised) {
        this.faultsRaised = faultsRaised;
    }

    public UUID getInspectorMembershipId() {
        return inspectorMembershipId;
    }

    public void setInspectorMembershipId(UUID inspectorMembershipId) {
        this.inspectorMembershipId = inspectorMembershipId;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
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

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<Inspection> query(EntityManager em) {
        return new QueryBuilder<>(em, Inspection.class);
    }
}
