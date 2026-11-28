package com.fixedregister.organisation.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

/**
 * A tenant. Row-level security on {@code id}: a transaction sees its active organisation, plus (read only) the
 * organisations its user belongs to, for the switcher.
 */
@Entity
@Table(name = "organisation")
public class Organisation extends BaseModel {
    public enum VerificationStatus { UNVERIFIED, PENDING, VERIFIED, REJECTED }

    public enum Status { ACTIVE, SUSPENDED }

    /** Who must use two-factor authentication: nobody, the Owner and Admins, or everyone. */
    public enum MfaPolicy {
        NONE, ADMINS, EVERYONE;

        /** Whether a member with this role must use two-factor authentication. */
        public boolean covers(String roleCode) {
            return switch (this) {
                case NONE -> false;
                case ADMINS -> "OWNER".equals(roleCode) || "ADMIN".equals(roleCode);
                case EVERYONE -> true;
            };
        }
    }

    /** ORG- plus 6 Crockford Base32 characters, e.g. ORG-7F3K92. */
    public static final String _code = "code";
    @Column(name = "code", nullable = false, unique = true, updatable = false)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "region_code", nullable = false)
    private String regionCode;

    @Column(name = "city")
    private String city;

    @Column(name = "digital_address")
    private String digitalAddress;

    @Column(name = "logo_key")
    private String logoKey;

    @Column(name = "registration_number")
    private String registrationNumber;

    @Column(name = "tin")
    private String tin;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false)
    private VerificationStatus verificationStatus = VerificationStatus.UNVERIFIED;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "mfa_policy", nullable = false)
    private MfaPolicy mfaPolicy = MfaPolicy.NONE;

    /** JSON: organisation steps of the setup wizard. */
    @Column(name = "setup_progress", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String setupProgress = "{}";

    /** JSON: organisation settings. */
    @Column(name = "settings", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String settings = "{}";

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRegionCode() {
        return regionCode;
    }

    public void setRegionCode(String regionCode) {
        this.regionCode = regionCode;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getDigitalAddress() {
        return digitalAddress;
    }

    public void setDigitalAddress(String digitalAddress) {
        this.digitalAddress = digitalAddress;
    }

    public String getLogoKey() {
        return logoKey;
    }

    public void setLogoKey(String logoKey) {
        this.logoKey = logoKey;
    }

    public String getRegistrationNumber() {
        return registrationNumber;
    }

    public void setRegistrationNumber(String registrationNumber) {
        this.registrationNumber = registrationNumber;
    }

    public String getTin() {
        return tin;
    }

    public void setTin(String tin) {
        this.tin = tin;
    }

    public VerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(VerificationStatus verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public MfaPolicy getMfaPolicy() {
        return mfaPolicy;
    }

    public void setMfaPolicy(MfaPolicy mfaPolicy) {
        this.mfaPolicy = mfaPolicy;
    }

    public String getSetupProgress() {
        return setupProgress;
    }

    public void setSetupProgress(String setupProgress) {
        this.setupProgress = setupProgress;
    }

    public String getSettings() {
        return settings;
    }

    public void setSettings(String settings) {
        this.settings = settings;
    }

    public static QueryBuilder<Organisation> query(EntityManager em) {
        return new QueryBuilder<>(em, Organisation.class);
    }
}
