package com.pointregister.notification;

/**
 * An SMS gateway: one implementation per provider (Hubtel, mNotify, Arkesel, ...; not chosen yet). {@link TextMessages}
 * is the only caller, after the asking transaction has committed.
 */
public interface SmsSender {
    /** Whether this sender can deliver at all; SMS features answer 503 {@code SMS_UNAVAILABLE} when it cannot. */
    default boolean available() {
        return true;
    }

    /** Sends {@code text} to an E.164 number; throws on a gateway failure. */
    void send(String toE164, String text);
}
