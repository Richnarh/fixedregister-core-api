package com.fixedregister.media.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A confirmed photo, short video or document. Unattached it is seen only by whoever uploaded it; attached to another
 * module's record ({@code targetType}, {@code targetId}) it is seen by whoever can see that record. A locked file is
 * evidence: the database refuses any change to it.
 */
@Entity
@Table(name = "media")
public class Media extends OrganisationRecord {

    public enum Kind { PHOTO, VIDEO, DOCUMENT }

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private Kind kind;

    @Column(name = "content_type", nullable = false, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "sha256", nullable = false, updatable = false)
    private String sha256;

    /** Never sent to clients: files are read through short-lived links. */
    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "caption")
    private String caption;

    public static final String _uploadedBy = "uploadedBy";
    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    public static final String _targetType = "targetType";
    @Column(name = "target_type")
    private String targetType;

    public static final String _targetId = "targetId";
    @Column(name = "target_id")
    private UUID targetId;

    @Column(name = "attached_at")
    private OffsetDateTime attachedAt;

    @Column(name = "locked", nullable = false)
    private boolean locked;

    @Column(name = "locked_at")
    private OffsetDateTime lockedAt;

    public boolean isAttached() {
        return targetId != null;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }

    public UUID getUploadedBy() {
        return uploadedBy;
    }

    public void setUploadedBy(UUID uploadedBy) {
        this.uploadedBy = uploadedBy;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public void setTargetId(UUID targetId) {
        this.targetId = targetId;
    }

    public OffsetDateTime getAttachedAt() {
        return attachedAt;
    }

    public void setAttachedAt(OffsetDateTime attachedAt) {
        this.attachedAt = attachedAt;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public OffsetDateTime getLockedAt() {
        return lockedAt;
    }

    public void setLockedAt(OffsetDateTime lockedAt) {
        this.lockedAt = lockedAt;
    }

    public static QueryBuilder<Media> query(EntityManager em) {
        return new QueryBuilder<>(em, Media.class);
    }
}
