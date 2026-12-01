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

/** How a kind of tracked date is reminded: offsets, overdue repeats, recipients, escalation, the custodian's channels. */
@Entity
@Table(name = "reminder_rule")
public class ReminderRule extends OrganisationRecord {
    public static final String _kind = "kind";
    @Column(name = "kind")
    private String kind;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _offsets = "offsets";
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "offsets")
    private Integer[] offsets;

    public static final String _overdueEveryDays = "overdueEveryDays";
    @Column(name = "overdue_every_days")
    private int overdueEveryDays;

    public static final String _recipients = "recipients";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "recipients", columnDefinition = "jsonb")
    private String recipients;

    public static final String _escalation = "escalation";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "escalation", columnDefinition = "jsonb")
    private String escalation;

    public static final String _custodianChannels = "custodianChannels";
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "custodian_channels")
    private String[] custodianChannels;

    public static final String _active = "active";
    @Column(name = "active")
    private boolean active;

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public Integer[] getOffsets() {
        return offsets;
    }

    public void setOffsets(Integer[] offsets) {
        this.offsets = offsets;
    }

    public int getOverdueEveryDays() {
        return overdueEveryDays;
    }

    public void setOverdueEveryDays(int overdueEveryDays) {
        this.overdueEveryDays = overdueEveryDays;
    }

    public String getRecipients() {
        return recipients;
    }

    public void setRecipients(String recipients) {
        this.recipients = recipients;
    }

    public String getEscalation() {
        return escalation;
    }

    public void setEscalation(String escalation) {
        this.escalation = escalation;
    }

    public String[] getCustodianChannels() {
        return custodianChannels;
    }

    public void setCustodianChannels(String[] custodianChannels) {
        this.custodianChannels = custodianChannels;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<ReminderRule> query(EntityManager em) {
        return new QueryBuilder<>(em, ReminderRule.class);
    }
}
