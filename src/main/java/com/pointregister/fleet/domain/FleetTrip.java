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

/** A trip of a vehicle: out with its start odometer, back with its end; one open trip per vehicle and per driver. */
@Entity
@Table(name = "fleet_trip")
public class FleetTrip extends OrganisationRecord {
    public enum Status { OPEN, CLOSED, CANCELLED }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _driverId = "driverId";
    @Column(name = "driver_id")
    private UUID driverId;

    public static final String _purpose = "purpose";
    @Column(name = "purpose", nullable = false)
    private String purpose;

    public static final String _origin = "origin";
    @Column(name = "origin")
    private String origin;

    public static final String _destination = "destination";
    @Column(name = "destination")
    private String destination;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    public static final String _startedAt = "startedAt";
    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    public static final String _startOdometer = "startOdometer";
    @Column(name = "start_odometer")
    private BigDecimal startOdometer;

    public static final String _endedAt = "endedAt";
    @Column(name = "ended_at")
    private OffsetDateTime endedAt;

    public static final String _endOdometer = "endOdometer";
    @Column(name = "end_odometer")
    private BigDecimal endOdometer;

    public static final String _distanceKm = "distanceKm";
    @Column(name = "distance_km")
    private BigDecimal distanceKm;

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

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public String getDestination() {
        return destination;
    }

    public void setDestination(String destination) {
        this.destination = destination;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public BigDecimal getStartOdometer() {
        return startOdometer;
    }

    public void setStartOdometer(BigDecimal startOdometer) {
        this.startOdometer = startOdometer;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(OffsetDateTime endedAt) {
        this.endedAt = endedAt;
    }

    public BigDecimal getEndOdometer() {
        return endOdometer;
    }

    public void setEndOdometer(BigDecimal endOdometer) {
        this.endOdometer = endOdometer;
    }

    public BigDecimal getDistanceKm() {
        return distanceKm;
    }

    public void setDistanceKm(BigDecimal distanceKm) {
        this.distanceKm = distanceKm;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<FleetTrip> query(EntityManager em) {
        return new QueryBuilder<>(em, FleetTrip.class);
    }
}
