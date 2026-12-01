package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A change of an asset's value in a book (append-only). */
@Entity
@Table(name = "value_adjustment")
public class ValueAdjustment extends OrganisationRecord {
    public enum Type { ADDITION, REVALUATION, IMPAIRMENT, IMPAIRMENT_REVERSAL, ESTIMATE_CHANGE, OPENING_BALANCE }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _bookId = "bookId";
    @Column(name = "book_id", nullable = false)
    private UUID bookId;

    public static final String _assetBookId = "assetBookId";
    @Column(name = "asset_book_id", nullable = false)
    private UUID assetBookId;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _amount = "amount";
    @Column(name = "amount")
    private BigDecimal amount;

    public static final String _newValue = "newValue";
    @Column(name = "new_value")
    private BigDecimal newValue;

    public static final String _oldValues = "oldValues";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "old_values", columnDefinition = "jsonb", nullable = false)
    private String oldValues = "{}";

    public static final String _newValues = "newValues";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "new_values", columnDefinition = "jsonb", nullable = false)
    private String newValues = "{}";

    public static final String _effectiveDate = "effectiveDate";
    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    public static final String _valuer = "valuer";
    @Column(name = "valuer")
    private String valuer;

    public static final String _reason = "reason";
    @Column(name = "reason")
    private String reason;

    public static final String _sourceType = "sourceType";
    @Column(name = "source_type")
    private String sourceType;

    public static final String _sourceId = "sourceId";
    @Column(name = "source_id")
    private UUID sourceId;

    public static final String _createdByMembershipId = "createdByMembershipId";
    @Column(name = "created_by_membership_id")
    private UUID createdByMembershipId;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getBookId() {
        return bookId;
    }

    public void setBookId(UUID bookId) {
        this.bookId = bookId;
    }

    public UUID getAssetBookId() {
        return assetBookId;
    }

    public void setAssetBookId(UUID assetBookId) {
        this.assetBookId = assetBookId;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public BigDecimal getNewValue() {
        return newValue;
    }

    public void setNewValue(BigDecimal newValue) {
        this.newValue = newValue;
    }

    public String getOldValues() {
        return oldValues;
    }

    public void setOldValues(String oldValues) {
        this.oldValues = oldValues;
    }

    public String getNewValues() {
        return newValues;
    }

    public void setNewValues(String newValues) {
        this.newValues = newValues;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }

    public String getValuer() {
        return valuer;
    }

    public void setValuer(String valuer) {
        this.valuer = valuer;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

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

    public UUID getCreatedByMembershipId() {
        return createdByMembershipId;
    }

    public void setCreatedByMembershipId(UUID createdByMembershipId) {
        this.createdByMembershipId = createdByMembershipId;
    }

    public static QueryBuilder<ValueAdjustment> query(EntityManager em) {
        return new QueryBuilder<>(em, ValueAdjustment.class);
    }
}
