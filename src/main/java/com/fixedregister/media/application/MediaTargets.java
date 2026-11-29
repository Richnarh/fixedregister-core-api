package com.fixedregister.media.application;

import java.util.UUID;

/**
 * Implemented by a module whose records hold media (the asset register: {@code asset}, {@code asset_event}). Media
 * attached to a record is visible exactly when the record is: the media module asks here and answers 404 otherwise.
 */
public interface MediaTargets {

    /** The target types this module owns, e.g. {@code asset}. */
    java.util.Set<String> types();

    /** Whether the signed-in person can see this record (it exists in their organisation and is within reach). */
    boolean canSee(String targetType, UUID targetId);
}
