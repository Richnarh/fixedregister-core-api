package com.pointregister.config;

import java.util.function.Supplier;

/**
 * Runs work in the system context even though the request is signed in: Hibernate's tenant filter is off and no
 * tenant is bound to new transactions, so the work binds the organisation it acts on itself with
 * {@link TenantSession#bind}. Row-level security still applies to every statement.
 * <p>
 * For the few flows that cross organisations on behalf of the signed-in person, such as switching organisation.
 * The work must open its own transaction inside {@link #run}.
 */
public final class SystemContext {
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();

    private SystemContext() {
    }

    public static boolean active() {
        return Boolean.TRUE.equals(ACTIVE.get());
    }

    public static <T> T run(Supplier<T> work) {
        Boolean previous = ACTIVE.get();
        ACTIVE.set(Boolean.TRUE);
        try {
            return work.get();
        } finally {
            if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous);
        }
    }
}
