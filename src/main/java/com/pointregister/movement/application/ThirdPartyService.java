package com.pointregister.movement.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.location.domain.LocationRules;
import com.pointregister.movement.domain.Movement;
import com.pointregister.movement.domain.MovementItem;
import com.pointregister.movement.domain.ThirdParty;
import com.pointregister.movement.domain.ThirdPartyRules;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.CurrentUser;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * The organisation's register of third parties: repairers, customers, contractors, lessors, agencies and people
 * outside the platform who may hold its assets. Names are unique per organisation, ignoring case. A third party is
 * closed rather than removed while movements name it, and a closed one takes no new movements.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ThirdPartyService {

    public record ThirdPartyInput(String name, ThirdParty.Type type, String contactPerson, String phone, String email,
                                  String digitalAddress, String notes, Long version) {
    }

    /** {@code assetsHeld} and {@code valueHeld}: what it holds now (open THIRD_PARTY movements). */
    public record ThirdPartyView(UUID id, String name, ThirdParty.Type type, String contactPerson, String phone,
                                 String email, String digitalAddress, String notes, boolean active, long assetsHeld,
                                 BigDecimal valueHeld, long version, OffsetDateTime createdAt) {
    }

    private final CrudService cs;

    public ThirdPartyService(CrudService cs) {
        this.cs = cs;
    }

    // ---- for the movement service

    /** The third party, if it exists in the organisation; 404 {@code THIRD_PARTY_NOT_FOUND} otherwise. */
    ThirdParty require(UUID id) {
        return cs.findById(ThirdParty.class, id)
                .filter(t -> t.getDeletedAt() == null)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Third party not found with id: " + id, "THIRD_PARTY_NOT_FOUND"));
    }

    /** A third party that can take a new movement; 409 {@code THIRD_PARTY_CLOSED} when closed. */
    ThirdParty requireActive(UUID id) {
        ThirdParty t = require(id);
        if (!t.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, t.getName() + " is closed: reopen it to send assets to it.", "THIRD_PARTY_CLOSED");
        }
        return t;
    }

    // ---- reading

    public PagedResult<ThirdPartyView> list(Pageable pageable, String search, ThirdParty.Type type, Boolean active) {
        Pagination<ThirdParty> pagination = new Pagination<>(ThirdParty.class, cs);
        PagedResult<ThirdParty> page = pagination.page(pageable, qb -> {
            qb.where(ThirdParty._organisationId, CurrentUser.organisationId()).andWhereIsNull(ThirdParty._deletedAt);
            if (type != null) qb.andWhere(ThirdParty._type, type);
            if (active != null) qb.andWhere(ThirdParty._active, active);
            String q = search == null ? null : search.strip();
            if (q != null && !q.isEmpty()) {
                qb.and().begin().whereLikeIgnoreCase(ThirdParty._name, q).orWhereLikeIgnoreCase(ThirdParty._contactPerson, q).end();
            }
            if (!pageable.getSort().isSorted()) qb.orderByAsc(ThirdParty._name).thenByAsc(ThirdParty._id);
        });
        return pagination.map(page, this::view);
    }

    public ThirdPartyView get(UUID id) {
        return view(require(id));
    }

    // ---- changing

    @Transactional
    public ThirdPartyView create(ThirdPartyInput in) {
        if (in.type() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose what kind of third party it is.", "TYPE_REQUIRED");
        }
        ThirdParty t = new ThirdParty();
        t.setOrganisationId(CurrentUser.organisationId());
        apply(t, in, true);
        return view(t);
    }

    /** Changes what is sent; an empty string clears an optional field. */
    @Transactional
    public ThirdPartyView update(UUID id, ThirdPartyInput in) {
        ThirdParty t = require(id);
        checkVersion(t, in.version());
        apply(t, in, false);
        return view(t);
    }

    /** A closed third party stays on its movements and takes no new ones; what it holds still comes back. */
    @Transactional
    public ThirdPartyView close(UUID id, Long version) {
        ThirdParty t = require(id);
        checkVersion(t, version);
        if (t.isActive()) {
            t.setActive(false);
            cs.save(t);
            cs.flush();
        }
        return view(t);
    }

    @Transactional
    public ThirdPartyView reopen(UUID id, Long version) {
        ThirdParty t = require(id);
        checkVersion(t, version);
        if (!t.isActive()) {
            t.setActive(true);
            cs.save(t);
            cs.flush();
        }
        return view(t);
    }

    // ---- helpers

    /** Everything is checked before the entity changes (an ApiError does not roll back). */
    private void apply(ThirdParty t, ThirdPartyInput in, boolean creating) {
        String name = creating || in.name() != null ? ThirdPartyRules.name(in.name()) : t.getName();
        String contact = in.contactPerson() == null ? t.getContactPerson()
                : ThirdPartyRules.text(in.contactPerson(), 200, "The contact person", "CONTACT_TOO_LONG");
        String phone = in.phone() == null ? t.getPhone() : ThirdPartyRules.phone(in.phone());
        String email = in.email() == null ? t.getEmail() : ThirdPartyRules.email(in.email());
        String address = in.digitalAddress() == null ? t.getDigitalAddress() : LocationRules.normaliseDigitalAddress(in.digitalAddress());
        String notes = in.notes() == null ? t.getNotes() : ThirdPartyRules.text(in.notes(), 2000, "The notes", "NOTES_TOO_LONG");
        if (!name.equalsIgnoreCase(Objects.requireNonNullElse(t.getName(), "")) && nameTaken(name, t.getId())) throw nameTaken(name);

        t.setName(name);
        if (in.type() != null) t.setType(in.type());
        t.setContactPerson(contact);
        t.setPhone(phone);
        t.setEmail(email);
        t.setDigitalAddress(address);
        t.setNotes(notes);
        try {
            cs.save(t);
            cs.flush();
        } catch (DataIntegrityViolationException | jakarta.persistence.PersistenceException e) {
            // two saves of one name at once: the unique index decides
            throw nameTaken(name);
        }
    }

    private boolean nameTaken(String name, UUID except) {
        return ThirdParty.query(cs.getEm())
                .where(ThirdParty._organisationId, CurrentUser.organisationId())
                .andWhereIsNull(ThirdParty._deletedAt)
                .andWhereTrimIgnoreCase(ThirdParty._name, name)
                .list().stream().anyMatch(t -> !t.getId().equals(except));
    }

    private static ApiError nameTaken(String name) {
        return new ApiError(HttpStatus.CONFLICT, "There is already a third party called " + name + ".", "THIRD_PARTY_NAME_TAKEN");
    }

    private static void checkVersion(ThirdParty t, Long version) {
        if (version == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        }
        if (version != t.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "Someone else changed this third party. Reload it and try again.", "VERSION_CONFLICT");
        }
    }

    private ThirdPartyView view(ThirdParty t) {
        Object[] held = cs.sql("""
                        SELECT count(*), COALESCE(sum(i.value), 0) FROM movement_item i
                        JOIN movement m ON m.organisation_id = i.organisation_id AND m.id = i.movement_id
                        WHERE m.third_party_id = :tp AND m.status = :status AND i.status = :dispatched""")
                .param("tp", t.getId())
                .param("status", Movement.Status.WITH_THIRD_PARTY.name())
                .param("dispatched", MovementItem.Status.DISPATCHED.name())
                .first(r -> new Object[]{r.get(0), r.get(1)})
                .orElse(new Object[]{0L, BigDecimal.ZERO});
        return new ThirdPartyView(t.getId(), t.getName(), t.getType(), t.getContactPerson(), t.getPhone(), t.getEmail(),
                t.getDigitalAddress(), t.getNotes(), t.isActive(), ((Number) held[0]).longValue(),
                held[1] instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(held[1])), t.getVersion(), t.getCreatedAt());
    }
}
