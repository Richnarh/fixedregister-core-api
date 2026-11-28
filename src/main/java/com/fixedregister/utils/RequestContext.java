package com.fixedregister.utils;

import com.fixedregister.exception.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who is calling and in which organisation, taken only from the verified access token (never from headers, paths
 * or bodies). This is the tenant context: {@link com.fixedregister.config.TenantTransactionManager} writes it into
 * every transaction for row-level security, and {@link com.fixedregister.config.OrganisationTenancy} uses it for
 * the Hibernate tenant filter.
 *
 * @param userId         the signed-in person (token {@code sub})
 * @param organisationId the active organisation (token {@code org})
 * @param membershipId   the person's membership in that organisation (token {@code mbr})
 * @param role           role code in the organisation, e.g. {@code OWNER}
 * @param amr            sign-in methods behind this session (e.g. {@code ["pwd"]})
 * @param authTime       when the person last proved who they are (step-up checks)
 */
public record RequestContext(UUID userId, UUID organisationId, UUID membershipId, String role,
                             List<String> amr, Instant authTime) {

    public RequestContext {
        amr = amr == null ? List.of() : List.copyOf(amr);
    }

    /** The current request's context, if it is authenticated with an access token. */
    public static Optional<RequestContext> find() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken) return Optional.empty();
        return auth.getDetails() instanceof RequestContext rc ? Optional.of(rc) : Optional.empty();
    }

    /** The current request's context; 401 when the request is not authenticated. */
    public static RequestContext current() {
        return find().orElseThrow(() -> new ApiError(HttpStatus.UNAUTHORIZED, "Not authenticated", "UNAUTHENTICATED"));
    }
}
