package com.fixedregister.config;

import jakarta.persistence.EntityManager;

import java.util.UUID;

/**
 * Writes the tenant context into the current transaction for PostgreSQL row-level security (V6): the policies read
 * {@code app.current_org} and {@code app.current_user} through {@code app_current_org()} / {@code app_current_user()}.
 * <p>
 * {@code set_config(..., true)} makes the values local to the transaction, so they can never leak to the next
 * request on a pooled connection. {@link TenantTransactionManager} calls this when a transaction begins; sign-up and
 * sign-in call it themselves once they know the organisation or the person.
 */
public final class TenantSession {
    private TenantSession() {
    }

    /** Binds the organisation and user (either may be null, which matches nothing) to the current transaction. */
    public static void bind(EntityManager em, UUID organisationId, UUID userId) {
        em.createNativeQuery("SELECT set_config('app.current_org', :org, true), set_config('app.current_user', :usr, true)")
                .setParameter("org", organisationId == null ? "" : organisationId.toString())
                .setParameter("usr", userId == null ? "" : userId.toString())
                .getSingleResult();
    }

    /** Binds only the user, keeping the organisation already bound. */
    public static void bindUser(EntityManager em, UUID userId) {
        em.createNativeQuery("SELECT set_config('app.current_user', :usr, true)")
                .setParameter("usr", userId == null ? "" : userId.toString())
                .getSingleResult();
    }
}
