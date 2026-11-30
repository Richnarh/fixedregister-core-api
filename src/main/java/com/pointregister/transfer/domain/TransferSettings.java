package com.pointregister.transfer.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** An organisation's transfer settings; the defaults apply while it has no row. */
@Entity
@Table(name = "organisation_transfer_settings")
public class TransferSettings extends OrganisationRecord {
    public static final String _approversRequired = "approversRequired";
    @Column(name = "approvers_required", nullable = false)
    private int approversRequired = 1;

    public static final String _approvalThreshold = "approvalThreshold";
    @Column(name = "approval_threshold")
    private BigDecimal approvalThreshold;

    public static final String _expiryDays = "expiryDays";
    @Column(name = "expiry_days", nullable = false)
    private int expiryDays = 14;

    public static final String _showInDirectory = "showInDirectory";
    @Column(name = "show_in_directory", nullable = false)
    private boolean showInDirectory = true;

    public int getApproversRequired() {
        return approversRequired;
    }

    public void setApproversRequired(int approversRequired) {
        this.approversRequired = approversRequired;
    }

    public BigDecimal getApprovalThreshold() {
        return approvalThreshold;
    }

    public void setApprovalThreshold(BigDecimal approvalThreshold) {
        this.approvalThreshold = approvalThreshold;
    }

    public int getExpiryDays() {
        return expiryDays;
    }

    public void setExpiryDays(int expiryDays) {
        this.expiryDays = expiryDays;
    }

    public boolean isShowInDirectory() {
        return showInDirectory;
    }

    public void setShowInDirectory(boolean showInDirectory) {
        this.showInDirectory = showInDirectory;
    }

    public static QueryBuilder<TransferSettings> query(EntityManager em) {
        return new QueryBuilder<>(em, TransferSettings.class);
    }
}
