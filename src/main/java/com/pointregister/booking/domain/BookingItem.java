package com.pointregister.booking.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** One asset of a booking: its rate, amount and any damage charged on its return (V63). */
@Entity
@Table(name = "booking_item")
public class BookingItem extends OrganisationRecord {
    public static final String _bookingId = "bookingId";
    @Column(name = "booking_id", nullable = false)
    private UUID bookingId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _ratePerDay = "ratePerDay";
    @Column(name = "rate_per_day", nullable = false)
    private BigDecimal ratePerDay = BigDecimal.ZERO;

    public static final String _amount = "amount";
    @Column(name = "amount", nullable = false)
    private BigDecimal amount = BigDecimal.ZERO;

    public static final String _damageCharge = "damageCharge";
    @Column(name = "damage_charge", nullable = false)
    private BigDecimal damageCharge = BigDecimal.ZERO;

    public static final String _damageNote = "damageNote";
    @Column(name = "damage_note")
    private String damageNote;

    public static final String _returned = "returned";
    @Column(name = "returned", nullable = false)
    private boolean returned;

    public UUID getBookingId() {
        return bookingId;
    }

    public void setBookingId(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public BigDecimal getRatePerDay() {
        return ratePerDay;
    }

    public void setRatePerDay(BigDecimal ratePerDay) {
        this.ratePerDay = ratePerDay;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public BigDecimal getDamageCharge() {
        return damageCharge;
    }

    public void setDamageCharge(BigDecimal damageCharge) {
        this.damageCharge = damageCharge;
    }

    public String getDamageNote() {
        return damageNote;
    }

    public void setDamageNote(String damageNote) {
        this.damageNote = damageNote;
    }

    public boolean isReturned() {
        return returned;
    }

    public void setReturned(boolean returned) {
        this.returned = returned;
    }

    public static QueryBuilder<BookingItem> query(EntityManager em) {
        return new QueryBuilder<>(em, BookingItem.class);
    }
}
