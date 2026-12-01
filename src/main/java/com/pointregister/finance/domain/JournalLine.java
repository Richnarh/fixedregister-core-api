package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A line of a journal a posting created (a debit or a credit on a mapped account). */
@Entity
@Table(name = "journal_line")
public class JournalLine extends OrganisationRecord {
    public static final String _sourceType = "sourceType";
    @Column(name = "source_type", nullable = false)
    private String sourceType;

    public static final String _sourceId = "sourceId";
    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    public static final String _lineDate = "lineDate";
    @Column(name = "line_date", nullable = false)
    private LocalDate lineDate;

    public static final String _accountRole = "accountRole";
    @Column(name = "account_role", nullable = false)
    private String accountRole;

    public static final String _account = "account";
    @Column(name = "account")
    private String account;

    public static final String _debit = "debit";
    @Column(name = "debit", nullable = false)
    private BigDecimal debit = BigDecimal.ZERO;

    public static final String _credit = "credit";
    @Column(name = "credit", nullable = false)
    private BigDecimal credit = BigDecimal.ZERO;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id")
    private UUID branchId;

    public static final String _costCentre = "costCentre";
    @Column(name = "cost_centre")
    private String costCentre;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _description = "description";
    @Column(name = "description")
    private String description;

    public static final String _exportId = "exportId";
    @Column(name = "export_id")
    private UUID exportId;

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
    }

    public LocalDate getLineDate() {
        return lineDate;
    }

    public void setLineDate(LocalDate lineDate) {
        this.lineDate = lineDate;
    }

    public String getAccountRole() {
        return accountRole;
    }

    public void setAccountRole(String accountRole) {
        this.accountRole = accountRole;
    }

    public String getAccount() {
        return account;
    }

    public void setAccount(String account) {
        this.account = account;
    }

    public BigDecimal getDebit() {
        return debit;
    }

    public void setDebit(BigDecimal debit) {
        this.debit = debit;
    }

    public BigDecimal getCredit() {
        return credit;
    }

    public void setCredit(BigDecimal credit) {
        this.credit = credit;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getCostCentre() {
        return costCentre;
    }

    public void setCostCentre(String costCentre) {
        this.costCentre = costCentre;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public UUID getExportId() {
        return exportId;
    }

    public void setExportId(UUID exportId) {
        this.exportId = exportId;
    }

    public static QueryBuilder<JournalLine> query(EntityManager em) {
        return new QueryBuilder<>(em, JournalLine.class);
    }
}
