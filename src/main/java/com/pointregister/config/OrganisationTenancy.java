package com.pointregister.config;

import com.pointregister.utils.RequestContext;
import org.hibernate.cfg.MultiTenancySettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * The application's guard on top of row-level security: every {@link com.pointregister.entities.OrganisationRecord}
 * is scoped to the organisation of the signed-in request (Hibernate discriminator multi-tenancy on
 * {@code organisation_id}).
 * <p>
 * The organisation comes only from the verified access token ({@link RequestContext}). Without one (sign-up,
 * sign-in, invitation links, startup) the session runs as {@link #SYSTEM}: Hibernate filters nothing and inserts
 * must carry an explicit organisation id, while row-level security still allows only the organisation bound with
 * {@link TenantSession#bind}. A row saved without one gets the {@code SYSTEM} marker, which the foreign key rejects,
 * so a missed case fails loudly instead of landing in no organisation.
 * <p>
 * The session's tenant is fixed when it opens. Open-in-view is off, so that is at the start of each transaction,
 * after the JWT filter has set the context.
 */
@Component
public class OrganisationTenancy implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {
    /** The tenant of work that is not done for one signed-in organisation. */
    public static final UUID SYSTEM = new UUID(0L, 0L);

    /** The tenant of a signed-in person with no organisation: matches no rows (never the system context). */
    public static final UUID NONE = new UUID(0L, 1L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        if (SystemContext.active()) return SYSTEM;
        return RequestContext.find()
                .map(ctx -> ctx.organisationId() == null ? NONE : ctx.organisationId())
                .orElse(SYSTEM);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }

    @Override
    public boolean isRoot(UUID tenantId) {
        return SYSTEM.equals(tenantId);
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
    }
}
