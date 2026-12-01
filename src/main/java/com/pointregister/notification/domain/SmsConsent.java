package com.pointregister.notification.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A member's agreement to receive text messages at a verified number (withdrawn when they opt out). */
@Entity
@Table(name = "sms_consent")
public class SmsConsent extends OrganisationRecord {
    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id")
    private UUID membershipId;

    public static final String _phoneE164 = "phoneE164";
    @Column(name = "phone_e164")
    private String phoneE164;

    public static final String _consentedAt = "consentedAt";
    @Column(name = "consented_at")
    private OffsetDateTime consentedAt;

    public static final String _withdrawnAt = "withdrawnAt";
    @Column(name = "withdrawn_at")
    private OffsetDateTime withdrawnAt;

    public static final String _source = "source";
    @Column(name = "source")
    private String source;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getPhoneE164() {
        return phoneE164;
    }

    public void setPhoneE164(String phoneE164) {
        this.phoneE164 = phoneE164;
    }

    public OffsetDateTime getConsentedAt() {
        return consentedAt;
    }

    public void setConsentedAt(OffsetDateTime consentedAt) {
        this.consentedAt = consentedAt;
    }

    public OffsetDateTime getWithdrawnAt() {
        return withdrawnAt;
    }

    public void setWithdrawnAt(OffsetDateTime withdrawnAt) {
        this.withdrawnAt = withdrawnAt;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public static QueryBuilder<SmsConsent> query(EntityManager em) {
        return new QueryBuilder<>(em, SmsConsent.class);
    }
}
