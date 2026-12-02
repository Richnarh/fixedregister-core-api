package com.pointregister.fleet.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A fill of a vehicle: litres, amount, the odometer, and whether the tank was filled (consumption runs between full fills). */
@Entity
@Table(name = "fleet_fuel")
public class FleetFuel extends OrganisationRecord {
    public enum FuelType { PETROL, DIESEL, LPG, CNG, ELECTRIC }

    public enum Payment { CASH, CARD, FUEL_CARD, ACCOUNT, MOBILE_MONEY }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _driverId = "driverId";
    @Column(name = "driver_id")
    private UUID driverId;

    public static final String _filledAt = "filledAt";
    @Column(name = "filled_at", nullable = false)
    private OffsetDateTime filledAt;

    public static final String _litres = "litres";
    @Column(name = "litres", nullable = false)
    private BigDecimal litres;

    public static final String _amount = "amount";
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _odometerKm = "odometerKm";
    @Column(name = "odometer_km")
    private BigDecimal odometerKm;

    public static final String _fullTank = "fullTank";
    @Column(name = "full_tank", nullable = false)
    private boolean fullTank = true;

    public static final String _fuelType = "fuelType";
    @Enumerated(EnumType.STRING)
    @Column(name = "fuel_type")
    private FuelType fuelType;

    public static final String _payment = "payment";
    @Enumerated(EnumType.STRING)
    @Column(name = "payment")
    private Payment payment;

    public static final String _station = "station";
    @Column(name = "station")
    private String station;

    public static final String _receiptNumber = "receiptNumber";
    @Column(name = "receipt_number")
    private String receiptNumber;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getDriverId() {
        return driverId;
    }

    public void setDriverId(UUID driverId) {
        this.driverId = driverId;
    }

    public OffsetDateTime getFilledAt() {
        return filledAt;
    }

    public void setFilledAt(OffsetDateTime filledAt) {
        this.filledAt = filledAt;
    }

    public BigDecimal getLitres() {
        return litres;
    }

    public void setLitres(BigDecimal litres) {
        this.litres = litres;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getOdometerKm() {
        return odometerKm;
    }

    public void setOdometerKm(BigDecimal odometerKm) {
        this.odometerKm = odometerKm;
    }

    public boolean isFullTank() {
        return fullTank;
    }

    public void setFullTank(boolean fullTank) {
        this.fullTank = fullTank;
    }

    public FuelType getFuelType() {
        return fuelType;
    }

    public void setFuelType(FuelType fuelType) {
        this.fuelType = fuelType;
    }

    public Payment getPayment() {
        return payment;
    }

    public void setPayment(Payment payment) {
        this.payment = payment;
    }

    public String getStation() {
        return station;
    }

    public void setStation(String station) {
        this.station = station;
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<FleetFuel> query(EntityManager em) {
        return new QueryBuilder<>(em, FleetFuel.class);
    }
}
