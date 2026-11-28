package com.fixedregister.organisation.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fixedregister.organisation.domain.Organisation;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * The organisation's details. PATCH takes name, region, city, digital address, registration number and TIN with
 * the {@code version} it read; everything else is read only here (code, statuses and policy change elsewhere).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OrganisationDTO {
    private UUID id;
    private String code;
    @Size(min = 2, max = 160)
    private String name;
    @Size(max = 4)
    private String regionCode;
    @Size(max = 120)
    private String city;
    @Size(max = 40)
    private String digitalAddress;
    private String logoKey;
    /** A link to the logo, valid 5 minutes. */
    private String logoUrl;
    @Size(max = 60)
    private String registrationNumber;
    @Size(max = 30)
    private String tin;
    private Organisation.VerificationStatus verificationStatus;
    private Organisation.Status status;
    private Organisation.MfaPolicy mfaPolicy;
    private Long version;
    private OffsetDateTime createdAt;

    /** Ask for an upload ticket: the file's type and exact size in bytes. */
    public record UploadRequest(@jakarta.validation.constraints.NotBlank String contentType,
                                @jakarta.validation.constraints.Positive long size) {
    }

    public record UploadedKey(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 300) String key) {
    }

    public record VerificationRequest(@jakarta.validation.constraints.NotEmpty @jakarta.validation.constraints.Size(max = 10)
                                      java.util.List<com.fixedregister.organisation.application.OrganisationFilesService.DocumentRequest> documents) {
    }

    /** {@code PUT /organisation/security-policy}: who must use two-factor authentication. */
    public record SecurityPolicyRequest(@jakarta.validation.constraints.NotNull Organisation.MfaPolicy mfaPolicy,
                                        @jakarta.validation.constraints.NotNull Long version) {
    }

    public static final String[] READ_ONLY = {"id", "code", "logoKey", "logoUrl", "verificationStatus", "status", "mfaPolicy",
            "version", "createdAt", "setupProgress", "settings", "createdBy", "updatedBy", "updatedAt", "deletedAt"};

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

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

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = logoUrl;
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

    public Organisation.VerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(Organisation.VerificationStatus verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public Organisation.Status getStatus() {
        return status;
    }

    public void setStatus(Organisation.Status status) {
        this.status = status;
    }

    public Organisation.MfaPolicy getMfaPolicy() {
        return mfaPolicy;
    }

    public void setMfaPolicy(Organisation.MfaPolicy mfaPolicy) {
        this.mfaPolicy = mfaPolicy;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
