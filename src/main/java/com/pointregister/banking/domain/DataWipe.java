package com.pointregister.banking.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A device's data wiped (NIST SP 800-88 clear, purge or destroy), with its numbered certificate. */
@Entity
@Table(name = "data_wipe")
public class DataWipe extends OrganisationRecord {
    /** Clear: overwritten; purge: cryptographic or firmware erase; destroy: shredded, crushed or degaussed. */
    public enum Method { CLEAR, PURGE, DESTROY }

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _wipedOn = "wipedOn";
    @Column(name = "wiped_on", nullable = false)
    private LocalDate wipedOn;

    public static final String _method = "method";
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false)
    private Method method;

    public static final String _standard = "standard";
    @Column(name = "standard", nullable = false)
    private String standard;

    public static final String _tool = "tool";
    @Column(name = "tool")
    private String tool;

    public static final String _mediaSerial = "mediaSerial";
    @Column(name = "media_serial")
    private String mediaSerial;

    public static final String _performedBy = "performedBy";
    @Column(name = "performed_by", nullable = false)
    private String performedBy;

    public static final String _witnessedBy = "witnessedBy";
    @Column(name = "witnessed_by")
    private String witnessedBy;

    public static final String _verified = "verified";
    @Column(name = "verified", nullable = false)
    private boolean verified;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public LocalDate getWipedOn() {
        return wipedOn;
    }

    public void setWipedOn(LocalDate wipedOn) {
        this.wipedOn = wipedOn;
    }

    public Method getMethod() {
        return method;
    }

    public void setMethod(Method method) {
        this.method = method;
    }

    public String getStandard() {
        return standard;
    }

    public void setStandard(String standard) {
        this.standard = standard;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String tool) {
        this.tool = tool;
    }

    public String getMediaSerial() {
        return mediaSerial;
    }

    public void setMediaSerial(String mediaSerial) {
        this.mediaSerial = mediaSerial;
    }

    public String getPerformedBy() {
        return performedBy;
    }

    public void setPerformedBy(String performedBy) {
        this.performedBy = performedBy;
    }

    public String getWitnessedBy() {
        return witnessedBy;
    }

    public void setWitnessedBy(String witnessedBy) {
        this.witnessedBy = witnessedBy;
    }

    public boolean isVerified() {
        return verified;
    }

    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public static QueryBuilder<DataWipe> query(EntityManager em) {
        return new QueryBuilder<>(em, DataWipe.class);
    }
}
