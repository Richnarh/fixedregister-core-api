package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** An asset of a disposal, with its share of the proceeds and the result in each book. */
@Entity
@Table(name = "disposal_item")
public class DisposalItem extends OrganisationRecord {
    public static final String _disposalId = "disposalId";
    @Column(name = "disposal_id", nullable = false)
    private UUID disposalId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _proceedsShare = "proceedsShare";
    @Column(name = "proceeds_share")
    private BigDecimal proceedsShare;

    public static final String _nbvAtDisposal = "nbvAtDisposal";
    @Column(name = "nbv_at_disposal")
    private BigDecimal nbvAtDisposal;

    public static final String _gainLossAccounting = "gainLossAccounting";
    @Column(name = "gain_loss_accounting")
    private BigDecimal gainLossAccounting;

    public static final String _taxProceeds = "taxProceeds";
    @Column(name = "tax_proceeds")
    private BigDecimal taxProceeds;

    public UUID getDisposalId() {
        return disposalId;
    }

    public void setDisposalId(UUID disposalId) {
        this.disposalId = disposalId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public BigDecimal getProceedsShare() {
        return proceedsShare;
    }

    public void setProceedsShare(BigDecimal proceedsShare) {
        this.proceedsShare = proceedsShare;
    }

    public BigDecimal getNbvAtDisposal() {
        return nbvAtDisposal;
    }

    public void setNbvAtDisposal(BigDecimal nbvAtDisposal) {
        this.nbvAtDisposal = nbvAtDisposal;
    }

    public BigDecimal getGainLossAccounting() {
        return gainLossAccounting;
    }

    public void setGainLossAccounting(BigDecimal gainLossAccounting) {
        this.gainLossAccounting = gainLossAccounting;
    }

    public BigDecimal getTaxProceeds() {
        return taxProceeds;
    }

    public void setTaxProceeds(BigDecimal taxProceeds) {
        this.taxProceeds = taxProceeds;
    }

    public static QueryBuilder<DisposalItem> query(EntityManager em) {
        return new QueryBuilder<>(em, DisposalItem.class);
    }
}
