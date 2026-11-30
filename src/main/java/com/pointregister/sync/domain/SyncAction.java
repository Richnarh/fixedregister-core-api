package com.pointregister.sync.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One action pushed by a device, kept by its idempotency key so a push sent again applies nothing twice. Written by
 * {@code SyncPushService} with an insert that claims the key ({@code ON CONFLICT}); read here.
 */
@Entity
@Table(name = "sync_action")
public class SyncAction extends OrganisationRecord {
    public enum Result { APPLIED, CONFLICT, REJECTED }

    public static final String _deviceId = "deviceId";
    @Column(name = "device_id", nullable = false)
    private UUID deviceId;

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "action_type", nullable = false)
    private String actionType;

    @Column(name = "entity_id")
    private UUID entityId;

    @Column(name = "occurred_at")
    private OffsetDateTime occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false)
    private Result result;

    @Column(name = "error_code")
    private String errorCode;

    @Column(name = "message")
    private String message;

    @Column(name = "new_version")
    private Long newVersion;

    public static final String _held = "held";
    @Column(name = "held", nullable = false)
    private boolean held;

    @Column(name = "payload", columnDefinition = "jsonb", insertable = false, updatable = false)
    private String payload;

    public UUID getDeviceId() {
        return deviceId;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getActionType() {
        return actionType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public Result getResult() {
        return result;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getMessage() {
        return message;
    }

    public Long getNewVersion() {
        return newVersion;
    }

    public boolean isHeld() {
        return held;
    }

    public String getPayload() {
        return payload;
    }

    public static QueryBuilder<SyncAction> query(EntityManager em) {
        return new QueryBuilder<>(em, SyncAction.class);
    }
}
