package com.pointregister.identity.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.domain.Membership;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.api.AuthRecords.*;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.identity.domain.RefreshToken;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.organisation.domain.Organisation;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/** The signed-in person: profile, organisations, active branch and sessions. */
@Service
@Transactional(readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
public class MeService {
    private final CrudService cs;
    private final SessionViews sessions;
    private final AccessService access;
    private final TokenService tokens;

    public MeService(CrudService cs, SessionViews sessions, AccessService access, TokenService tokens) {
        this.cs = cs;
        this.sessions = sessions;
        this.access = access;
        this.tokens = tokens;
    }

    public SessionView me() {
        RequestContext ctx = RequestContext.current();
        return sessions.build(cs.getById(AppUser.class, ctx.userId()), cs.getById(Membership.class, ctx.membershipId()));
    }

    @Transactional
    public SessionView updateProfile(UpdateProfileRequest request) {
        AppUser user = cs.getById(AppUser.class, CurrentUser.id());
        String name = JavaUtils.trimToNull(request.fullName());
        if (name != null) user.setFullName(name);
        cs.save(user);
        cs.flush();
        return me();
    }

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    /** Marks one of the person's own setup-wizard steps skipped, or resumes it ({@code app_user.setup_progress}). */
    @Transactional
    public void setSetupStepSkipped(String key, boolean skipped) {
        AppUser user = cs.getById(AppUser.class, CurrentUser.id());
        tools.jackson.databind.node.ObjectNode node;
        try {
            node = JSON.readTree(user.getSetupProgress()) instanceof tools.jackson.databind.node.ObjectNode o ? o : JSON.createObjectNode();
        } catch (RuntimeException e) {
            node = JSON.createObjectNode();
        }
        java.util.Set<String> keys = new java.util.TreeSet<>();
        node.path("skipped").forEach(k -> keys.add(k.asString()));
        if (skipped) keys.add(key);
        else keys.remove(key);
        tools.jackson.databind.node.ArrayNode list = node.putArray("skipped");
        keys.forEach(list::add);
        user.setSetupProgress(JSON.writeValueAsString(node));
        cs.save(user);
        cs.flush();
    }

    /** The organisations the person belongs to, for the switcher. */
    public List<OrganisationChoice> organisations() {
        RequestContext ctx = RequestContext.current();
        // native: the person's memberships in other organisations are outside this session's tenant filter, but the
        // own_memberships policy lets them through
        List<Object[]> rows = cs.getEm().createNativeQuery("""
                        SELECT o.id, o.code, o.name, m.role_code
                        FROM membership m JOIN organisation o ON o.id = m.organisation_id
                        WHERE m.user_id = :user AND m.status = 'ACTIVE' AND o.status = 'ACTIVE'
                        ORDER BY o.name""")
                .setParameter("user", ctx.userId())
                .getResultList();
        List<OrganisationChoice> choices = new ArrayList<>();
        for (Object[] r : rows) {
            UUID id = (UUID) r[0];
            choices.add(new OrganisationChoice(id, (String) r[1], (String) r[2], (String) r[3], id.equals(ctx.organisationId())));
        }
        return choices;
    }

    /**
     * Saves the branch the person works in; it must be open and within their reach. {@code branchId} null: All branches.
     * A view setting only.
     */
    @Transactional
    public SessionView setActiveBranch(ActiveBranchRequest request) {
        if (request.branchId() == null) {
            access.rememberActiveBranch(CurrentUser.membershipId(), null);
            cs.flush();
            return me();
        }
        Branch branch = cs.getById(Branch.class, request.branchId());
        access.requireReachable(branch);
        if (!branch.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "This branch is closed.", "BRANCH_CLOSED");
        }
        access.rememberActiveBranch(CurrentUser.membershipId(), branch.getId());
        cs.flush();
        return me();
    }

    /**
     * Sets the sector the person works in (the switcher); null for All sectors. A view setting only. 404
     * {@code SECTOR_NOT_FOUND} for a sector that is not enabled or out of the person's reach.
     */
    @Transactional
    public SessionView setActiveSector(ActiveSectorRequest request) {
        String code = request == null || request.sectorCode() == null || request.sectorCode().isBlank() ? null
                : request.sectorCode().trim().toUpperCase(java.util.Locale.ROOT);
        if (code != null) {
            boolean enabled = com.pointregister.catalogue.domain.OrganisationSector.query(cs.getEm())
                    .where(com.pointregister.catalogue.domain.OrganisationSector._sectorCode, code)
                    .andWhereIsNull(com.pointregister.catalogue.domain.OrganisationSector._deletedAt).count() > 0;
            if (!enabled) throw new ApiError(HttpStatus.NOT_FOUND, "Sector not found", "SECTOR_NOT_FOUND");
            access.requireSector(code);
        }
        access.rememberActiveSector(CurrentUser.membershipId(), code);
        cs.flush();
        return me();
    }

    public record SessionInfo(UUID id, String device, String ip, OffsetDateTime lastUsedAt, OffsetDateTime signedInAt,
                              boolean current) {
    }

    /** The person's active sign-ins, one row per refresh-token family (the newest token of each). */
    public List<SessionInfo> sessions(String currentRawRefreshToken) {
        OffsetDateTime now = AppTime.now();
        String currentHash = currentRawRefreshToken == null ? null : JavaUtils.sha256(currentRawRefreshToken);
        Map<UUID, RefreshToken> newest = new LinkedHashMap<>();
        RefreshToken.query(cs.getEm())
                .where(RefreshToken._userId, CurrentUser.id())
                .andWhereIsNull(RefreshToken._revokedAt)
                .andWhere(RefreshToken._expiresAt, ">", now)
                .orderByDesc(RefreshToken._lastUsedAt)
                .list().forEach(t -> newest.putIfAbsent(t.getFamilyId(), t));
        return newest.values().stream()
                .map(t -> new SessionInfo(t.getFamilyId(), t.getDeviceName(), t.getIp(), t.getLastUsedAt(),
                        t.getAuthTime(), t.getTokenHash().equals(currentHash)))
                .toList();
    }

    /** Signs out one session (a refresh-token family) of the person. */
    @Transactional
    public void revokeSession(UUID familyId) {
        long owned = RefreshToken.query(cs.getEm())
                .where(RefreshToken._familyId, familyId)
                .andWhere(RefreshToken._userId, CurrentUser.id())
                .count();
        if (owned == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Session not found", "NOT_FOUND");
        tokens.revokeFamily(familyId);
    }

    /** Signs out every session of the person except the current one; returns how many tokens were revoked. */
    @Transactional
    public int revokeOtherSessions(String currentRawRefreshToken) {
        UUID keep = null;
        if (currentRawRefreshToken != null) {
            RefreshToken current = RefreshToken.query(cs.getEm())
                    .where(RefreshToken._tokenHash, JavaUtils.sha256(currentRawRefreshToken))
                    .execute();
            if (current != null && current.getUserId().equals(CurrentUser.id())) keep = current.getFamilyId();
        }
        return cs.sql("UPDATE refresh_token SET revoked_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE user_id = :user AND revoked_at IS NULL AND (CAST(:keep AS uuid) IS NULL OR family_id <> CAST(:keep AS uuid))")
                .param("user", CurrentUser.id())
                .param("keep", keep == null ? null : keep.toString())
                .update();
    }
}
