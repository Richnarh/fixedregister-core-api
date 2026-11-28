package com.fixedregister.organisation.application;

import com.fixedregister.audit.application.AuditService;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.organisation.api.OrganisationDTO;
import com.fixedregister.organisation.domain.Organisation;
import com.fixedregister.reference.application.ReferenceService;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.CurrentUser;
import com.fixedregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** The active organisation's details, and creating a new organisation at sign-up. */
@Service
@Transactional(readOnly = true)
public class OrganisationService {
    private static final int CODE_ATTEMPTS = 5;

    private final CrudService cs;
    private final AuditService audit;
    private final ReferenceService reference;

    public OrganisationService(CrudService cs, AuditService audit, ReferenceService reference) {
        this.cs = cs;
        this.audit = audit;
        this.reference = reference;
    }

    public OrganisationDTO current() {
        return toDto(cs.getById(Organisation.class, CurrentUser.organisationId()));
    }

    @Transactional
    public OrganisationDTO update(OrganisationDTO dto) {
        Organisation organisation = cs.getById(Organisation.class, CurrentUser.organisationId());
        if (dto.getVersion() != null && dto.getVersion() != organisation.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "The organisation was changed by someone else. Reload and try again.", "VERSION_CONFLICT");
        }
        if (dto.getName() != null && dto.getName().isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the organisation name.", "NAME_REQUIRED");
        }
        if (dto.getRegionCode() != null && !reference.regionExists(dto.getRegionCode())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a valid region.", "REGION_INVALID");
        }
        Map<String, Object> changes = changes(organisation, dto);
        JavaUtils.copyNonNull(dto, organisation, OrganisationDTO.READ_ONLY);
        organisation.setName(organisation.getName().trim());
        organisation.setRegionCode(organisation.getRegionCode().trim().toUpperCase(Locale.ROOT));
        cs.save(organisation);
        cs.flush();
        audit.record(organisation.getId(), CurrentUser.id(), "ORGANISATION_UPDATED", "organisation", organisation.getId(),
                changes.isEmpty() ? null : changes);
        return toDto(organisation);
    }

    /**
     * Inserts a new organisation with a fresh code (ORG- plus 6 Crockford Base32 characters), retrying on the rare
     * collision. The caller has already bound {@code id} as the transaction's organisation.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Organisation createForSignup(UUID id, String name, String regionCode) {
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            String code = "ORG-" + JavaUtils.crockford(6);
            // ON CONFLICT: codes of other organisations are invisible under row-level security, but the unique index
            // still arbitrates, so a taken code inserts nothing and we draw another
            int inserted = cs.sql("""
                            INSERT INTO organisation (id, code, name, region_code, created_at, updated_at)
                            VALUES (:id, :code, :name, :region, :now, :now)
                            ON CONFLICT (code) DO NOTHING""")
                    .param("id", id)
                    .param("code", code)
                    .param("name", name)
                    .param("region", regionCode)
                    .param("now", AppTime.now())
                    .update();
            if (inserted == 1) return cs.getById(Organisation.class, id);
        }
        throw new IllegalStateException("Could not draw a free organisation code");
    }

    /** The organisations the signed-in person belongs to, by name (for the switcher). */
    public List<Organisation> byIds(Collection<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return Organisation.query(cs.getEm()).whereIn(Organisation._id, ids).orderByAsc(Organisation._name).list();
    }

    private static Map<String, Object> changes(Organisation o, OrganisationDTO dto) {
        Map<String, Object> changes = new LinkedHashMap<>();
        diff(changes, "name", o.getName(), dto.getName());
        diff(changes, "regionCode", o.getRegionCode(), dto.getRegionCode());
        diff(changes, "city", o.getCity(), dto.getCity());
        diff(changes, "digitalAddress", o.getDigitalAddress(), dto.getDigitalAddress());
        diff(changes, "registrationNumber", o.getRegistrationNumber(), dto.getRegistrationNumber());
        diff(changes, "tin", o.getTin(), dto.getTin());
        return changes;
    }

    private static void diff(Map<String, Object> changes, String field, String before, String after) {
        if (after != null && !after.equals(before)) changes.put(field, Arrays.asList(before, after));
    }

    public OrganisationDTO toDto(Organisation organisation) {
        return JavaUtils.copyNonNull(organisation, new OrganisationDTO());
    }
}
