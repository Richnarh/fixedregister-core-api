package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One asset's charge in a run (several months at once for a catch-up). */
@Entity
@Table(name = "depreciation_line")
public class DepreciationLine extends OrganisationRecord {
    /** CATCH_UP: months missed (a backdated asset); FINAL: the last charge, down to the residual value. */
    public enum Kind { REGULAR, CATCH_UP, FINAL }

    public static final String _runId = "runId";
    @Column(name = "run_id", nullable = false)
    private UUID runId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _assetBookId = "assetBookId";
    @Column(name = "asset_book_id", nullable = false)
    private UUID assetBookId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id")
    private UUID branchId;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _months = "months";
    @Column(name = "months", nullable = false)
    private int months;

    public static final String _amount = "amount";
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    public static final String _units = "units";
    @Column(name = "units")
    private BigDecimal units;

    public static final String _nbvBefore = "nbvBefore";
    @Column(name = "nbv_before", nullable = false)
    private BigDecimal nbvBefore;

    public static final String _nbvAfter = "nbvAfter";
    @Column(name = "nbv_after", nullable = false)
    private BigDecimal nbvAfter;

    public static final String _assetBookVersion = "assetBookVersion";
    @Column(name = "asset_book_version", nullable = false)
    private long assetBookVersion;

    public static final String _depreciatedToBefore = "depreciatedToBefore";
    @Column(name = "depreciated_to_before")
    private LocalDate depreciatedToBefore;

    public static final String _shadowBefore = "shadowBefore";
    @Column(name = "shadow_before")
    private BigDecimal shadowBefore;

    public static final String _shadowAfter = "shadowAfter";
    @Column(name = "shadow_after")
    private BigDecimal shadowAfter;

    public UUID getRunId() {
        return runId;
    }

    public void setRunId(UUID runId) {
        this.runId = runId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getAssetBookId() {
        return assetBookId;
    }

    public void setAssetBookId(UUID assetBookId) {
        this.assetBookId = assetBookId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public int getMonths() {
        return months;
    }

    public void setMonths(int months) {
        this.months = months;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public BigDecimal getUnits() {
        return units;
    }

    public void setUnits(BigDecimal units) {
        this.units = units;
    }

    public BigDecimal getNbvBefore() {
        return nbvBefore;
    }

    public void setNbvBefore(BigDecimal nbvBefore) {
        this.nbvBefore = nbvBefore;
    }

    public BigDecimal getNbvAfter() {
        return nbvAfter;
    }

    public void setNbvAfter(BigDecimal nbvAfter) {
        this.nbvAfter = nbvAfter;
    }

    public long getAssetBookVersion() {
        return assetBookVersion;
    }

    public void setAssetBookVersion(long assetBookVersion) {
        this.assetBookVersion = assetBookVersion;
    }

    public LocalDate getDepreciatedToBefore() {
        return depreciatedToBefore;
    }

    public void setDepreciatedToBefore(LocalDate depreciatedToBefore) {
        this.depreciatedToBefore = depreciatedToBefore;
    }

    public BigDecimal getShadowBefore() {
        return shadowBefore;
    }

    public void setShadowBefore(BigDecimal shadowBefore) {
        this.shadowBefore = shadowBefore;
    }

    public BigDecimal getShadowAfter() {
        return shadowAfter;
    }

    public void setShadowAfter(BigDecimal shadowAfter) {
        this.shadowAfter = shadowAfter;
    }

    public static QueryBuilder<DepreciationLine> query(EntityManager em) {
        return new QueryBuilder<>(em, DepreciationLine.class);
    }
}
