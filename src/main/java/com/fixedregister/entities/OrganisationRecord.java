package com.fixedregister.entities;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/**
 * A record that belongs to one organisation (a tenant table).
 * <p>
 * Isolation is enforced twice:
 * <ol>
 *   <li>by PostgreSQL row-level security on {@code organisation_id} (V6), using the organisation that
 *       {@link com.fixedregister.config.TenantTransactionManager} sets on every transaction;</li>
 *   <li>by this Hibernate {@link TenantId}: on a signed-in request it is filled in from the token's organisation on
 *       insert, every query is filtered by it, and a record of another organisation can't be loaded or saved.</li>
 * </ol>
 * Work that runs before anyone is signed in (sign-up, invitation links) runs in the system context and must set
 * {@link #setOrganisationId} itself, after binding the organisation with {@code TenantSession.bind}.
 */
@MappedSuperclass
public abstract class OrganisationRecord extends BaseModel {
    public static final String _organisationId = "organisationId";

    @TenantId
    @Column(name = "organisation_id", nullable = false, updatable = false)
    private UUID organisationId;

    public UUID getOrganisationId() {
        return organisationId;
    }

    public void setOrganisationId(UUID organisationId) {
        this.organisationId = organisationId;
    }
}
