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

/** The organisation's sender name, reply-to, sign-off, quiet hours and text message allowance. */
@Entity
@Table(name = "notification_settings")
public class NotificationSettings extends OrganisationRecord {
    public static final String _senderName = "senderName";
    @Column(name = "sender_name")
    private String senderName;

    public static final String _replyTo = "replyTo";
    @Column(name = "reply_to")
    private String replyTo;

    public static final String _signoff = "signoff";
    @Column(name = "signoff")
    private String signoff;

    public static final String _quietFrom = "quietFrom";
    @Column(name = "quiet_from")
    private LocalTime quietFrom;

    public static final String _quietTo = "quietTo";
    @Column(name = "quiet_to")
    private LocalTime quietTo;

    public static final String _smsAllowance = "smsAllowance";
    @Column(name = "sms_allowance")
    private int smsAllowance;

    public static final String _usageMonth = "usageMonth";
    @Column(name = "usage_month")
    private LocalDate usageMonth;

    public static final String _smsUsed = "smsUsed";
    @Column(name = "sms_used")
    private int smsUsed;

    public static final String _allowanceWarnedMonth = "allowanceWarnedMonth";
    @Column(name = "allowance_warned_month")
    private LocalDate allowanceWarnedMonth;

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getReplyTo() {
        return replyTo;
    }

    public void setReplyTo(String replyTo) {
        this.replyTo = replyTo;
    }

    public String getSignoff() {
        return signoff;
    }

    public void setSignoff(String signoff) {
        this.signoff = signoff;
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

    public int getSmsAllowance() {
        return smsAllowance;
    }

    public void setSmsAllowance(int smsAllowance) {
        this.smsAllowance = smsAllowance;
    }

    public LocalDate getUsageMonth() {
        return usageMonth;
    }

    public void setUsageMonth(LocalDate usageMonth) {
        this.usageMonth = usageMonth;
    }

    public int getSmsUsed() {
        return smsUsed;
    }

    public void setSmsUsed(int smsUsed) {
        this.smsUsed = smsUsed;
    }

    public LocalDate getAllowanceWarnedMonth() {
        return allowanceWarnedMonth;
    }

    public void setAllowanceWarnedMonth(LocalDate allowanceWarnedMonth) {
        this.allowanceWarnedMonth = allowanceWarnedMonth;
    }

    public static QueryBuilder<NotificationSettings> query(EntityManager em) {
        return new QueryBuilder<>(em, NotificationSettings.class);
    }
}
