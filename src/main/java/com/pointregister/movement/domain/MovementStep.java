package com.pointregister.movement.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One step of a movement's timeline: who did what, when and (from a phone) where. Append-only.
 */
@Entity
@Table(name = "movement_step")
public class MovementStep extends OrganisationRecord {


    public static final String _movementId = "movementId";
    @Column(name = "movement_id", nullable = false, updatable = false)
    private UUID movementId;

    public static final String _step = "step";
    @Column(name = "step", nullable = false, updatable = false)
    private String step;

    public static final String _occurredAt = "occurredAt";
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private OffsetDateTime occurredAt;

    public static final String _actorEmail = "actorEmail";
    @Column(name = "actor_email", updatable = false)
    private String actorEmail;

    public static final String _latitude = "latitude";
    @Column(name = "latitude", updatable = false)
    private Double latitude;

    public static final String _longitude = "longitude";
    @Column(name = "longitude", updatable = false)
    private Double longitude;

    public static final String _data = "data";
    @Column(name = "data", nullable = false, updatable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String data = "{}";


    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public String getStep() {
        return step;
    }

    public void setStep(String step) {
        this.step = step;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(OffsetDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getActorEmail() {
        return actorEmail;
    }

    public void setActorEmail(String actorEmail) {
        this.actorEmail = actorEmail;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    public static QueryBuilder<MovementStep> query(EntityManager em) {
        return new QueryBuilder<>(em, MovementStep.class);
    }
}
