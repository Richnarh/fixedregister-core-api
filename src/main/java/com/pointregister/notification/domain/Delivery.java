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

/** One sending of a notification by email or text, with its attempts and what the provider said. */
@Entity
@Table(name = "delivery")
public class Delivery extends OrganisationRecord {
    public enum Channel { EMAIL, SMS }

    public enum Status { QUEUED, HELD_QUIET, SENT, DELIVERED, FAILED, FALLBACK }

    public static final String _notificationId = "notificationId";
    @Column(name = "notification_id")
    private UUID notificationId;

    public static final String _channel = "channel";
    @Enumerated(EnumType.STRING)
    @Column(name = "channel")
    private Channel channel;

    public static final String _toAddress = "toAddress";
    @Column(name = "to_address")
    private String toAddress;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private Status status;

    public static final String _attempts = "attempts";
    @Column(name = "attempts")
    private int attempts;

    public static final String _nextAttemptAt = "nextAttemptAt";
    @Column(name = "next_attempt_at")
    private OffsetDateTime nextAttemptAt;

    public static final String _provider = "provider";
    @Column(name = "provider")
    private String provider;

    public static final String _providerId = "providerId";
    @Column(name = "provider_id")
    private String providerId;

    public static final String _error = "error";
    @Column(name = "error")
    private String error;

    public static final String _cost = "cost";
    @Column(name = "cost")
    private BigDecimal cost;

    public static final String _sentAt = "sentAt";
    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    public static final String _deliveredAt = "deliveredAt";
    @Column(name = "delivered_at")
    private OffsetDateTime deliveredAt;

    public UUID getNotificationId() {
        return notificationId;
    }

    public void setNotificationId(UUID notificationId) {
        this.notificationId = notificationId;
    }

    public Channel getChannel() {
        return channel;
    }

    public void setChannel(Channel channel) {
        this.channel = channel;
    }

    public String getToAddress() {
        return toAddress;
    }

    public void setToAddress(String toAddress) {
        this.toAddress = toAddress;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public OffsetDateTime getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(OffsetDateTime nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String providerId) {
        this.providerId = providerId;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public BigDecimal getCost() {
        return cost;
    }

    public void setCost(BigDecimal cost) {
        this.cost = cost;
    }

    public OffsetDateTime getSentAt() {
        return sentAt;
    }

    public void setSentAt(OffsetDateTime sentAt) {
        this.sentAt = sentAt;
    }

    public OffsetDateTime getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(OffsetDateTime deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public static QueryBuilder<Delivery> query(EntityManager em) {
        return new QueryBuilder<>(em, Delivery.class);
    }
}
