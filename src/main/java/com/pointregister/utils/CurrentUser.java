package com.pointregister.utils;

import java.util.UUID;

/**
 * Shortcuts over {@link RequestContext} for the person and organisation behind the current request, taken from the
 * verified JWT. Never trust a user or organisation id sent by the client; use this instead.
 */
public final class CurrentUser {
    private CurrentUser() {}

    /** The signed-in person; 401 when nobody is signed in. */
    public static UUID id() {
        return RequestContext.current().userId();
    }

    /** The active organisation; 401 when nobody is signed in. */
    public static UUID organisationId() {
        return RequestContext.current().organisationId();
    }

    /** The membership in the active organisation. */
    public static UUID membershipId() {
        return RequestContext.current().membershipId();
    }

    /** The role code in the active organisation. */
    public static String role() {
        return RequestContext.current().role();
    }
}
