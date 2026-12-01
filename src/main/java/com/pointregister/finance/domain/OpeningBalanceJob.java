package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** An opening balance upload: checked (with its report and totals), then imported once. */
@Entity
@Table(name = "opening_balance_job")
public class OpeningBalanceJob extends OrganisationRecord {
    public enum Status { VALIDATED, INVALID, IMPORTED }

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    public static final String _fileKey = "fileKey";
    @Column(name = "file_key", nullable = false)
    private String fileKey;

    public static final String _fileName = "fileName";
    @Column(name = "file_name")
    private String fileName;

    public static final String _cutOver = "cutOver";
    @Column(name = "cut_over", nullable = false)
    private LocalDate cutOver;

    public static final String _assetCount = "assetCount";
    @Column(name = "asset_count", nullable = false)
    private int assetCount;

    public static final String _poolCount = "poolCount";
    @Column(name = "pool_count", nullable = false)
    private int poolCount;

    public static final String _errorCount = "errorCount";
    @Column(name = "error_count", nullable = false)
    private int errorCount;

    public static final String _problems = "problems";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "problems", columnDefinition = "jsonb", nullable = false)
    private String problems = "[]";

    public static final String _totalCost = "totalCost";
    @Column(name = "total_cost", nullable = false)
    private BigDecimal totalCost = BigDecimal.ZERO;

    public static final String _totalAccumulated = "totalAccumulated";
    @Column(name = "total_accumulated", nullable = false)
    private BigDecimal totalAccumulated = BigDecimal.ZERO;

    public static final String _trialCost = "trialCost";
    @Column(name = "trial_cost")
    private BigDecimal trialCost;

    public static final String _trialAccumulated = "trialAccumulated";
    @Column(name = "trial_accumulated")
    private BigDecimal trialAccumulated;

    public static final String _mismatchNote = "mismatchNote";
    @Column(name = "mismatch_note")
    private String mismatchNote;

    public static final String _importedCount = "importedCount";
    @Column(name = "imported_count", nullable = false)
    private int importedCount;

    public static final String _uploadedBy = "uploadedBy";
    @Column(name = "uploaded_by")
    private UUID uploadedBy;

    public static final String _validatedAt = "validatedAt";
    @Column(name = "validated_at")
    private OffsetDateTime validatedAt;

    public static final String _importedAt = "importedAt";
    @Column(name = "imported_at")
    private OffsetDateTime importedAt;

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getFileKey() {
        return fileKey;
    }

    public void setFileKey(String fileKey) {
        this.fileKey = fileKey;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public LocalDate getCutOver() {
        return cutOver;
    }

    public void setCutOver(LocalDate cutOver) {
        this.cutOver = cutOver;
    }

    public int getAssetCount() {
        return assetCount;
    }

    public void setAssetCount(int assetCount) {
        this.assetCount = assetCount;
    }

    public int getPoolCount() {
        return poolCount;
    }

    public void setPoolCount(int poolCount) {
        this.poolCount = poolCount;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public void setErrorCount(int errorCount) {
        this.errorCount = errorCount;
    }

    public String getProblems() {
        return problems;
    }

    public void setProblems(String problems) {
        this.problems = problems;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public void setTotalCost(BigDecimal totalCost) {
        this.totalCost = totalCost;
    }

    public BigDecimal getTotalAccumulated() {
        return totalAccumulated;
    }

    public void setTotalAccumulated(BigDecimal totalAccumulated) {
        this.totalAccumulated = totalAccumulated;
    }

    public BigDecimal getTrialCost() {
        return trialCost;
    }

    public void setTrialCost(BigDecimal trialCost) {
        this.trialCost = trialCost;
    }

    public BigDecimal getTrialAccumulated() {
        return trialAccumulated;
    }

    public void setTrialAccumulated(BigDecimal trialAccumulated) {
        this.trialAccumulated = trialAccumulated;
    }

    public String getMismatchNote() {
        return mismatchNote;
    }

    public void setMismatchNote(String mismatchNote) {
        this.mismatchNote = mismatchNote;
    }

    public int getImportedCount() {
        return importedCount;
    }

    public void setImportedCount(int importedCount) {
        this.importedCount = importedCount;
    }

    public UUID getUploadedBy() {
        return uploadedBy;
    }

    public void setUploadedBy(UUID uploadedBy) {
        this.uploadedBy = uploadedBy;
    }

    public OffsetDateTime getValidatedAt() {
        return validatedAt;
    }

    public void setValidatedAt(OffsetDateTime validatedAt) {
        this.validatedAt = validatedAt;
    }

    public OffsetDateTime getImportedAt() {
        return importedAt;
    }

    public void setImportedAt(OffsetDateTime importedAt) {
        this.importedAt = importedAt;
    }

    public static QueryBuilder<OpeningBalanceJob> query(EntityManager em) {
        return new QueryBuilder<>(em, OpeningBalanceJob.class);
    }
}
