package com.pointregister.report.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One full data export: built in the background, then kept as a ZIP in private storage. */
@Entity
@Table(name = "data_export")
public class DataExport extends OrganisationRecord {
    public enum Status { QUEUED, RUNNING, DONE, FAILED }

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.QUEUED;

    public static final String _includeMedia = "includeMedia";
    @Column(name = "include_media", nullable = false, updatable = false)
    private boolean includeMedia = true;

    @Column(name = "include_audit", nullable = false, updatable = false)
    private boolean includeAudit;

    @Column(name = "include_members", nullable = false, updatable = false)
    private boolean includeMembers;

    public boolean isIncludeAudit() {
        return includeAudit;
    }

    public void setIncludeAudit(boolean includeAudit) {
        this.includeAudit = includeAudit;
    }

    public boolean isIncludeMembers() {
        return includeMembers;
    }

    public void setIncludeMembers(boolean includeMembers) {
        this.includeMembers = includeMembers;
    }

    public static final String _requestedByMembershipId = "requestedByMembershipId";
    @Column(name = "requested_by_membership_id", updatable = false)
    private UUID requestedByMembershipId;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    @Column(name = "storage_key")
    private String storageKey;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(name = "tables")
    private Integer tables;

    @Column(name = "files")
    private Integer files;

    @Column(name = "error")
    private String error;

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public boolean isIncludeMedia() {
        return includeMedia;
    }

    public void setIncludeMedia(boolean includeMedia) {
        this.includeMedia = includeMedia;
    }

    public UUID getRequestedByMembershipId() {
        return requestedByMembershipId;
    }

    public void setRequestedByMembershipId(UUID requestedByMembershipId) {
        this.requestedByMembershipId = requestedByMembershipId;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(OffsetDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public Integer getTables() {
        return tables;
    }

    public void setTables(Integer tables) {
        this.tables = tables;
    }

    public Integer getFiles() {
        return files;
    }

    public void setFiles(Integer files) {
        this.files = files;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public static QueryBuilder<DataExport> query(EntityManager em) {
        return new QueryBuilder<>(em, DataExport.class);
    }
}
