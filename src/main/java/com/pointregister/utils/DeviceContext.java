package com.pointregister.utils;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The offline action being applied by {@code /sync/push}: which device sent it, when it happened on the device and
 * where. The asset ledger stores them in the event's data ({@code device}), on events of the device's own organisation
 * only (a transfer's completion also writes the other organisation's ledger); the event's own time stays the server's.
 * Bound for the duration of one action only.
 */
public record DeviceContext(UUID organisationId, UUID deviceId, String actionKey, OffsetDateTime occurredAt, Double latitude,
                            Double longitude, Double accuracy) {
    private static final ThreadLocal<DeviceContext> CURRENT = new ThreadLocal<>();

    public static Optional<DeviceContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** Runs {@code work} with this context bound, and unbinds it afterwards whatever happens. */
    public <T> T run(Supplier<T> work) {
        DeviceContext previous = CURRENT.get();
        CURRENT.set(this);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Whether events of this organisation record the device (its own organisation only). */
    public boolean recordedBy(UUID organisation) {
        return organisationId != null && organisationId.equals(organisation);
    }

    /** What an event records of the device: its id, the action's key and the position when known. */
    public Map<String, Object> describe() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("deviceId", deviceId.toString());
        if (actionKey != null) out.put("actionKey", actionKey);
        if (occurredAt != null) out.put("occurredAt", occurredAt.toString());
        if (latitude != null && longitude != null) {
            Map<String, Object> gps = new LinkedHashMap<>();
            gps.put("lat", latitude);
            gps.put("lng", longitude);
            if (accuracy != null) gps.put("accuracy", accuracy);
            out.put("gps", gps);
        }
        return out;
    }
}
