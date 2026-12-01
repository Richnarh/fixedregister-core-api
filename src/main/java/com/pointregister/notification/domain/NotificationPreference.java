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

/** A member's choice for a type (its channels, the digest), or their quiet hours (type '*'). */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference extends OrganisationRecord {
    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id")
    private UUID membershipId;

    public static final String _typeKey = "typeKey";
    @Column(name = "type_key")
    private String typeKey;

    public static final String _channels = "channels";
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "channels")
    private String[] channels;

    public static final String _digest = "digest";
    @Column(name = "digest")
    private Boolean digest;

    public static final String _quietFrom = "quietFrom";
    @Column(name = "quiet_from")
    private LocalTime quietFrom;

    public static final String _quietTo = "quietTo";
    @Column(name = "quiet_to")
    private LocalTime quietTo;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getTypeKey() {
        return typeKey;
    }

    public void setTypeKey(String typeKey) {
        this.typeKey = typeKey;
    }

    public String[] getChannels() {
        return channels;
    }

    public void setChannels(String[] channels) {
        this.channels = channels;
    }

    public Boolean getDigest() {
        return digest;
    }

    public void setDigest(Boolean digest) {
        this.digest = digest;
    }

    public LocalTime getQuietFrom() {
        return quietFrom;
    }

    public void setQuietFrom(LocalTime quietFrom) {
        this.quietFrom = quietFrom;
    }

    public LocalTime getQuietTo() {
        return quietTo;
    }

    public void setQuietTo(LocalTime quietTo) {
        this.quietTo = quietTo;
    }

    public static QueryBuilder<NotificationPreference> query(EntityManager em) {
        return new QueryBuilder<>(em, NotificationPreference.class);
    }
}
