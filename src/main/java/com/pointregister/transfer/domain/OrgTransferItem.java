package com.pointregister.transfer.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.util.UUID;

/** One asset of a transfer: the sender's asset (never shown to the receiver), the snapshot the receiver sees, and the receiver's mapping. */
@Entity
@Table(name = "org_transfer_item")
public class OrgTransferItem extends BaseModel {
    public enum Status { INCLUDED, RECEIVED, SHORT, REFUSED }

    public static final String _transferId = "transferId";
    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    public static final String _sourceAssetId = "sourceAssetId";
    @Column(name = "source_asset_id", nullable = false)
    private UUID sourceAssetId;

    public static final String _snapshot = "snapshot";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "snapshot", columnDefinition = "jsonb", nullable = false)
    private String snapshot = "{}";

    public static final String _share = "share";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "share", columnDefinition = "jsonb", nullable = false)
    private String share = "{}";

    public static final String _priceShare = "priceShare";
    @Column(name = "price_share")
    private BigDecimal priceShare;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.INCLUDED;

    public static final String _conditionDispatch = "conditionDispatch";
    @Column(name = "condition_dispatch")
    private String conditionDispatch;

    public static final String _conditionReceipt = "conditionReceipt";
    @Column(name = "condition_receipt")
    private String conditionReceipt;

    public static final String _targetCategoryId = "targetCategoryId";
    @Column(name = "target_category_id")
    private UUID targetCategoryId;

    public static final String _targetBranchId = "targetBranchId";
    @Column(name = "target_branch_id")
    private UUID targetBranchId;

    public static final String _targetLocationId = "targetLocationId";
    @Column(name = "target_location_id")
    private UUID targetLocationId;

    public static final String _targetCode = "targetCode";
    @Column(name = "target_code")
    private String targetCode;

    public static final String _targetCodeGenerated = "targetCodeGenerated";
    @Column(name = "target_code_generated", nullable = false)
    private boolean targetCodeGenerated;

    public static final String _acquisitionCost = "acquisitionCost";
    @Column(name = "acquisition_cost")
    private BigDecimal acquisitionCost;

    public static final String _targetAssetId = "targetAssetId";
    @Column(name = "target_asset_id")
    private UUID targetAssetId;

    public UUID getTransferId() {
        return transferId;
    }

    public void setTransferId(UUID transferId) {
        this.transferId = transferId;
    }

    public UUID getSourceAssetId() {
        return sourceAssetId;
    }

    public void setSourceAssetId(UUID sourceAssetId) {
        this.sourceAssetId = sourceAssetId;
    }

    public String getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(String snapshot) {
        this.snapshot = snapshot;
    }

    public String getShare() {
        return share;
    }

    public void setShare(String share) {
        this.share = share;
    }

    public BigDecimal getPriceShare() {
        return priceShare;
    }

    public void setPriceShare(BigDecimal priceShare) {
        this.priceShare = priceShare;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getConditionDispatch() {
        return conditionDispatch;
    }

    public void setConditionDispatch(String conditionDispatch) {
        this.conditionDispatch = conditionDispatch;
    }

    public String getConditionReceipt() {
        return conditionReceipt;
    }

    public void setConditionReceipt(String conditionReceipt) {
        this.conditionReceipt = conditionReceipt;
    }

    public UUID getTargetCategoryId() {
        return targetCategoryId;
    }

    public void setTargetCategoryId(UUID targetCategoryId) {
        this.targetCategoryId = targetCategoryId;
    }

    public UUID getTargetBranchId() {
        return targetBranchId;
    }

    public void setTargetBranchId(UUID targetBranchId) {
        this.targetBranchId = targetBranchId;
    }

    public UUID getTargetLocationId() {
        return targetLocationId;
    }

    public void setTargetLocationId(UUID targetLocationId) {
        this.targetLocationId = targetLocationId;
    }

    public String getTargetCode() {
        return targetCode;
    }

    public void setTargetCode(String targetCode) {
        this.targetCode = targetCode;
    }

    public boolean isTargetCodeGenerated() {
        return targetCodeGenerated;
    }

    public void setTargetCodeGenerated(boolean targetCodeGenerated) {
        this.targetCodeGenerated = targetCodeGenerated;
    }

    public BigDecimal getAcquisitionCost() {
        return acquisitionCost;
    }

    public void setAcquisitionCost(BigDecimal acquisitionCost) {
        this.acquisitionCost = acquisitionCost;
    }

    public UUID getTargetAssetId() {
        return targetAssetId;
    }

    public void setTargetAssetId(UUID targetAssetId) {
        this.targetAssetId = targetAssetId;
    }

    public static QueryBuilder<OrgTransferItem> query(EntityManager em) {
        return new QueryBuilder<>(em, OrgTransferItem.class);
    }
}
