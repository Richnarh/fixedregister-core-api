package com.pointregister.transfer.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A file the sender shares with an item; copied into the receiver's storage after completion. */
@Entity
@Table(name = "org_transfer_file")
public class OrgTransferFile extends BaseModel {
    public enum CopyStatus { PENDING, COPIED, FAILED }

    public static final String _transferId = "transferId";
    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    public static final String _itemId = "itemId";
    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    public static final String _sourceMediaId = "sourceMediaId";
    @Column(name = "source_media_id", nullable = false)
    private UUID sourceMediaId;

    public static final String _kind = "kind";
    @Column(name = "kind", nullable = false)
    private String kind;

    public static final String _label = "label";
    @Column(name = "label")
    private String label;

    public static final String _contentType = "contentType";
    @Column(name = "content_type")
    private String contentType;

    public static final String _size = "size";
    @Column(name = "size")
    private Long size;

    public static final String _checksum = "checksum";
    @Column(name = "checksum")
    private String checksum;

    public static final String _targetMediaId = "targetMediaId";
    @Column(name = "target_media_id")
    private UUID targetMediaId;

    public static final String _copyStatus = "copyStatus";
    @Enumerated(EnumType.STRING)
    @Column(name = "copy_status", nullable = false)
    private CopyStatus copyStatus = CopyStatus.PENDING;

    public static final String _attempts = "attempts";
    @Column(name = "attempts", nullable = false)
    private int attempts;

    public static final String _lastError = "lastError";
    @Column(name = "last_error")
    private String lastError;

    public static final String _nextAttemptAt = "nextAttemptAt";
    @Column(name = "next_attempt_at")
    private OffsetDateTime nextAttemptAt;

    public UUID getTransferId() {
        return transferId;
    }

    public void setTransferId(UUID transferId) {
        this.transferId = transferId;
    }

    public UUID getItemId() {
        return itemId;
    }

    public void setItemId(UUID itemId) {
        this.itemId = itemId;
    }

    public UUID getSourceMediaId() {
        return sourceMediaId;
    }

    public void setSourceMediaId(UUID sourceMediaId) {
        this.sourceMediaId = sourceMediaId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Long getSize() {
        return size;
    }

    public void setSize(Long size) {
        this.size = size;
    }

    public String getChecksum() {
        return checksum;
    }

    public void setChecksum(String checksum) {
        this.checksum = checksum;
    }

    public UUID getTargetMediaId() {
        return targetMediaId;
    }

    public void setTargetMediaId(UUID targetMediaId) {
        this.targetMediaId = targetMediaId;
    }

    public CopyStatus getCopyStatus() {
        return copyStatus;
    }

    public void setCopyStatus(CopyStatus copyStatus) {
        this.copyStatus = copyStatus;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public OffsetDateTime getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(OffsetDateTime nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public static QueryBuilder<OrgTransferFile> query(EntityManager em) {
        return new QueryBuilder<>(em, OrgTransferFile.class);
    }
}
