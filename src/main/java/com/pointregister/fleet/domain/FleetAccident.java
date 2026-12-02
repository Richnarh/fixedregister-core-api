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

/** A vehicle accident: where and how, injuries, the police report, the other party and the insurance claim; it files a damage report on the vehicle. */
@Entity
@Table(name = "fleet_accident")
public class FleetAccident extends OrganisationRecord {
    public enum ClaimStatus { NONE, FILED, APPROVED, SETTLED, REJECTED }

    public enum Status { OPEN, CLOSED }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _driverId = "driverId";
    @Column(name = "driver_id")
    private UUID driverId;

    public static final String _occurredAt = "occurredAt";
    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    public static final String _location = "location";
    @Column(name = "location", nullable = false)
    private String location;

    public static final String _description = "description";
    @Column(name = "description", nullable = false)
    private String description;

    public static final String _injuries = "injuries";
    @Column(name = "injuries", nullable = false)
    private boolean injuries;

    public static final String _injuryNote = "injuryNote";
    @Column(name = "injury_note")
    private String injuryNote;

    public static final String _policeStation = "policeStation";
    @Column(name = "police_station")
    private String policeStation;

    public static final String _policeReportNumber = "policeReportNumber";
    @Column(name = "police_report_number")
    private String policeReportNumber;

    public static final String _thirdPartyName = "thirdPartyName";
    @Column(name = "third_party_name")
    private String thirdPartyName;

    public static final String _thirdPartyVehicle = "thirdPartyVehicle";
    @Column(name = "third_party_vehicle")
    private String thirdPartyVehicle;

    public static final String _thirdPartyInsurer = "thirdPartyInsurer";
    @Column(name = "third_party_insurer")
    private String thirdPartyInsurer;

    public static final String _thirdPartyPhone = "thirdPartyPhone";
    @Column(name = "third_party_phone")
    private String thirdPartyPhone;

    public static final String _damageReportId = "damageReportId";
    @Column(name = "damage_report_id")
    private UUID damageReportId;

    public static final String _claimStatus = "claimStatus";
    @Enumerated(EnumType.STRING)
    @Column(name = "claim_status", nullable = false)
    private ClaimStatus claimStatus = ClaimStatus.NONE;

    public static final String _claimNumber = "claimNumber";
    @Column(name = "claim_number")
    private String claimNumber;

    public static final String _claimAmount = "claimAmount";
    @Column(name = "claim_amount")
    private BigDecimal claimAmount;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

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

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(OffsetDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isInjuries() {
        return injuries;
    }

    public void setInjuries(boolean injuries) {
        this.injuries = injuries;
    }

    public String getInjuryNote() {
        return injuryNote;
    }

    public void setInjuryNote(String injuryNote) {
        this.injuryNote = injuryNote;
    }

    public String getPoliceStation() {
        return policeStation;
    }

    public void setPoliceStation(String policeStation) {
        this.policeStation = policeStation;
    }

    public String getPoliceReportNumber() {
        return policeReportNumber;
    }

    public void setPoliceReportNumber(String policeReportNumber) {
        this.policeReportNumber = policeReportNumber;
    }

    public String getThirdPartyName() {
        return thirdPartyName;
    }

    public void setThirdPartyName(String thirdPartyName) {
        this.thirdPartyName = thirdPartyName;
    }

    public String getThirdPartyVehicle() {
        return thirdPartyVehicle;
    }

    public void setThirdPartyVehicle(String thirdPartyVehicle) {
        this.thirdPartyVehicle = thirdPartyVehicle;
    }

    public String getThirdPartyInsurer() {
        return thirdPartyInsurer;
    }

    public void setThirdPartyInsurer(String thirdPartyInsurer) {
        this.thirdPartyInsurer = thirdPartyInsurer;
    }

    public String getThirdPartyPhone() {
        return thirdPartyPhone;
    }

    public void setThirdPartyPhone(String thirdPartyPhone) {
        this.thirdPartyPhone = thirdPartyPhone;
    }

    public UUID getDamageReportId() {
        return damageReportId;
    }

    public void setDamageReportId(UUID damageReportId) {
        this.damageReportId = damageReportId;
    }

    public ClaimStatus getClaimStatus() {
        return claimStatus;
    }

    public void setClaimStatus(ClaimStatus claimStatus) {
        this.claimStatus = claimStatus;
    }

    public String getClaimNumber() {
        return claimNumber;
    }

    public void setClaimNumber(String claimNumber) {
        this.claimNumber = claimNumber;
    }

    public BigDecimal getClaimAmount() {
        return claimAmount;
    }

    public void setClaimAmount(BigDecimal claimAmount) {
        this.claimAmount = claimAmount;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public static QueryBuilder<FleetAccident> query(EntityManager em) {
        return new QueryBuilder<>(em, FleetAccident.class);
    }
}
