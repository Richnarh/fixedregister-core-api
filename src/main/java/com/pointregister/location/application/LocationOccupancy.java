package com.pointregister.location.application;

import java.util.UUID;

/**
 * What other modules keep in a location, asked before it is closed. The asset register implements it; the location
 * module knows nothing of assets, and no service depends on the other (no bean cycle).
 */
public interface LocationOccupancy {
    /** How many things this module still keeps in the location (0 lets it close). */
    long countIn(UUID locationId);

    /** The 409 code when {@link #countIn} is not 0, e.g. LOCATION_HAS_ASSETS. */
    String blockedCode();

    /** What to tell the person, e.g. "Move the assets in it first.". */
    String blockedMessage();
}
