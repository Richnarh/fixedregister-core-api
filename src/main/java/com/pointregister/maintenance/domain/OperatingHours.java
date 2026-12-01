package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A category's operating hours (the scheduled hours uptime is counted against). */
@Entity
@Table(name = "operating_hours")
public class OperatingHours extends OrganisationRecord {
    public static final String _categoryId = "categoryId";
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    public static final String _weeklySchedule = "weeklySchedule";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "weekly_schedule", columnDefinition = "jsonb", nullable = false)
    private String weeklySchedule = "{}";

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getWeeklySchedule() {
        return weeklySchedule;
    }

    public void setWeeklySchedule(String weeklySchedule) {
        this.weeklySchedule = weeklySchedule;
    }

    public static QueryBuilder<OperatingHours> query(EntityManager em) {
        return new QueryBuilder<>(em, OperatingHours.class);
    }
}
