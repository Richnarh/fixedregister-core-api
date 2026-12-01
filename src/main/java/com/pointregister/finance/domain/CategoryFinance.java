package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** A category's finance defaults, copied into each asset's books. */
@Entity
@Table(name = "category_finance")
public class CategoryFinance extends OrganisationRecord {
    public static final String _categoryId = "categoryId";
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    public static final String _method = "method";
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false)
    private AssetBook.Method method = AssetBook.Method.STRAIGHT_LINE;

    public static final String _annualRate = "annualRate";
    @Column(name = "annual_rate")
    private BigDecimal annualRate;

    public static final String _lifeMonths = "lifeMonths";
    @Column(name = "life_months")
    private Integer lifeMonths;

    public static final String _residualPercent = "residualPercent";
    @Column(name = "residual_percent", nullable = false)
    private BigDecimal residualPercent = BigDecimal.ZERO;

    public static final String _meterFieldKey = "meterFieldKey";
    @Column(name = "meter_field_key")
    private String meterFieldKey;

    public static final String _totalUnits = "totalUnits";
    @Column(name = "total_units")
    private BigDecimal totalUnits;

    public static final String _graClass = "graClass";
    @Enumerated(EnumType.STRING)
    @Column(name = "gra_class", nullable = false)
    private AssetBook.GraClass graClass = AssetBook.GraClass.CLASS_3;

    public static final String _measurement = "measurement";
    @Enumerated(EnumType.STRING)
    @Column(name = "measurement", nullable = false)
    private AssetBook.Measurement measurement = AssetBook.Measurement.COST;

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public AssetBook.Method getMethod() {
        return method;
    }

    public void setMethod(AssetBook.Method method) {
        this.method = method;
    }

    public BigDecimal getAnnualRate() {
        return annualRate;
    }

    public void setAnnualRate(BigDecimal annualRate) {
        this.annualRate = annualRate;
    }

    public Integer getLifeMonths() {
        return lifeMonths;
    }

    public void setLifeMonths(Integer lifeMonths) {
        this.lifeMonths = lifeMonths;
    }

    public BigDecimal getResidualPercent() {
        return residualPercent;
    }

    public void setResidualPercent(BigDecimal residualPercent) {
        this.residualPercent = residualPercent;
    }

    public String getMeterFieldKey() {
        return meterFieldKey;
    }

    public void setMeterFieldKey(String meterFieldKey) {
        this.meterFieldKey = meterFieldKey;
    }

    public BigDecimal getTotalUnits() {
        return totalUnits;
    }

    public void setTotalUnits(BigDecimal totalUnits) {
        this.totalUnits = totalUnits;
    }

    public AssetBook.GraClass getGraClass() {
        return graClass;
    }

    public void setGraClass(AssetBook.GraClass graClass) {
        this.graClass = graClass;
    }

    public AssetBook.Measurement getMeasurement() {
        return measurement;
    }

    public void setMeasurement(AssetBook.Measurement measurement) {
        this.measurement = measurement;
    }

    public static QueryBuilder<CategoryFinance> query(EntityManager em) {
        return new QueryBuilder<>(em, CategoryFinance.class);
    }
}
