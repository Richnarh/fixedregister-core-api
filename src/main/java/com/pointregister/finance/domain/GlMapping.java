package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A category's general ledger accounts (no category: the organisation's default). */
@Entity
@Table(name = "gl_mapping")
public class GlMapping extends OrganisationRecord {
    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _assetCost = "assetCost";
    @Column(name = "asset_cost")
    private String assetCost;

    public static final String _accumulatedDepreciation = "accumulatedDepreciation";
    @Column(name = "accumulated_depreciation")
    private String accumulatedDepreciation;

    public static final String _depreciationExpense = "depreciationExpense";
    @Column(name = "depreciation_expense")
    private String depreciationExpense;

    public static final String _disposalGainLoss = "disposalGainLoss";
    @Column(name = "disposal_gain_loss")
    private String disposalGainLoss;

    public static final String _revaluationSurplus = "revaluationSurplus";
    @Column(name = "revaluation_surplus")
    private String revaluationSurplus;

    public static final String _biologicalAssets = "biologicalAssets";
    @Column(name = "biological_assets")
    private String biologicalAssets;

    public static final String _fairValueGainLoss = "fairValueGainLoss";
    @Column(name = "fair_value_gain_loss")
    private String fairValueGainLoss;

    public String getBiologicalAssets() {
        return biologicalAssets;
    }

    public void setBiologicalAssets(String biologicalAssets) {
        this.biologicalAssets = biologicalAssets;
    }

    public String getFairValueGainLoss() {
        return fairValueGainLoss;
    }

    public void setFairValueGainLoss(String fairValueGainLoss) {
        this.fairValueGainLoss = fairValueGainLoss;
    }

    public static final String _impairmentLoss = "impairmentLoss";
    @Column(name = "impairment_loss")
    private String impairmentLoss;

    public static final String _proceedsClearing = "proceedsClearing";
    @Column(name = "proceeds_clearing")
    private String proceedsClearing;

    public static final String _retainedEarnings = "retainedEarnings";
    @Column(name = "retained_earnings")
    private String retainedEarnings;

    public static final String _costCentreByBranch = "costCentreByBranch";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "cost_centre_by_branch", columnDefinition = "jsonb", nullable = false)
    private String costCentreByBranch = "{}";

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getAssetCost() {
        return assetCost;
    }

    public void setAssetCost(String assetCost) {
        this.assetCost = assetCost;
    }

    public String getAccumulatedDepreciation() {
        return accumulatedDepreciation;
    }

    public void setAccumulatedDepreciation(String accumulatedDepreciation) {
        this.accumulatedDepreciation = accumulatedDepreciation;
    }

    public String getDepreciationExpense() {
        return depreciationExpense;
    }

    public void setDepreciationExpense(String depreciationExpense) {
        this.depreciationExpense = depreciationExpense;
    }

    public String getDisposalGainLoss() {
        return disposalGainLoss;
    }

    public void setDisposalGainLoss(String disposalGainLoss) {
        this.disposalGainLoss = disposalGainLoss;
    }

    public String getRevaluationSurplus() {
        return revaluationSurplus;
    }

    public void setRevaluationSurplus(String revaluationSurplus) {
        this.revaluationSurplus = revaluationSurplus;
    }

    public String getImpairmentLoss() {
        return impairmentLoss;
    }

    public void setImpairmentLoss(String impairmentLoss) {
        this.impairmentLoss = impairmentLoss;
    }

    public String getProceedsClearing() {
        return proceedsClearing;
    }

    public void setProceedsClearing(String proceedsClearing) {
        this.proceedsClearing = proceedsClearing;
    }

    public String getRetainedEarnings() {
        return retainedEarnings;
    }

    public void setRetainedEarnings(String retainedEarnings) {
        this.retainedEarnings = retainedEarnings;
    }

    public String getCostCentreByBranch() {
        return costCentreByBranch;
    }

    public void setCostCentreByBranch(String costCentreByBranch) {
        this.costCentreByBranch = costCentreByBranch;
    }

    public static QueryBuilder<GlMapping> query(EntityManager em) {
        return new QueryBuilder<>(em, GlMapping.class);
    }
}
