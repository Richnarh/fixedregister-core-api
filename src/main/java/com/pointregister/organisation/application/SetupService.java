package com.pointregister.organisation.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.domain.Invitation;
import com.pointregister.catalogue.application.SectorService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.application.MeService;
import com.pointregister.identity.application.WorkEmailService;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.organisation.domain.Organisation;
import com.pointregister.utils.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/**
 * The "complete your setup" wizard ({@code GET /setup/progress}). Each person has their own steps (phone, two-factor
 * authentication, and a work email for Apple relay users); Owners and Admins (ORG_MANAGE) also see the organisation's
 * (sectors, details, branches, invitations). A step is done from the data itself, never by ticking it, except the branch
 * review, which may be confirmed. Skipped steps are kept per person ({@code app_user.setup_progress}) and per
 * organisation ({@code organisation.setup_progress}), and can be resumed.
 * <p>
 * Two-factor authentication cannot be skipped when the organisation's policy requires it of the person's role.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class SetupService {
    public static final String PHONE = "phone";
    public static final String TWO_FACTOR = "two_factor";
    public static final String WORK_EMAIL = "work_email";
    public static final String ORGANISATION_DETAILS = "organisation_details";
    public static final String BRANCHES = "branches";
    public static final String INVITE_USERS = "invite_users";
    public static final String SECTORS = "sectors";
    private static final Set<String> USER_STEPS = Set.of(PHONE, TWO_FACTOR, WORK_EMAIL);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;
    private final AccessService access;
    private final MeService me;
    private final WorkEmailService workEmails;
    private final SectorService sectors;

    public SetupService(CrudService cs, AccessService access, MeService me, WorkEmailService workEmails, SectorService sectors) {
        this.cs = cs;
        this.access = access;
        this.me = me;
        this.workEmails = workEmails;
        this.sectors = sectors;
    }

    /** {@code scope}: USER or ORGANISATION. */
    public record Step(String key, String scope, boolean done, boolean skipped, boolean required, boolean skippable) {
    }

    /** {@code percent}: share of steps done; {@code finished}: every step done or skipped (the banner can go). */
    public record Progress(List<Step> steps, int percent, boolean finished) {
    }

    public enum StepState { SKIPPED, OPEN, DONE }

    public Progress progress() {
        RequestContext ctx = RequestContext.current();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        Organisation organisation = cs.getById(Organisation.class, ctx.organisationId());
        Set<String> userSkipped = skipped(read(user.getSetupProgress()));
        ObjectNode orgState = read(organisation.getSetupProgress());
        Set<String> orgSkipped = skipped(orgState);

        List<Step> steps = new ArrayList<>();
        steps.add(userStep(PHONE, user.getPhoneVerifiedAt() != null, false, userSkipped));
        steps.add(userStep(TWO_FACTOR, user.isMfaEnabled(), organisation.getMfaPolicy().covers(ctx.role()), userSkipped));
        if (workEmails.isRelayUser(user)) {
            steps.add(userStep(WORK_EMAIL, user.getNotificationEmailVerifiedAt() != null, false, userSkipped));
        }
        if (access.can("ORG_MANAGE")) {
            boolean details = filled(organisation.getLogoKey()) || filled(organisation.getRegistrationNumber())
                    || filled(organisation.getTin()) || filled(organisation.getDigitalAddress());
            boolean branches = orgState.path("branchesReviewed").asBoolean(false) || Branch.query(cs.getEm()).count() > 1;
            boolean invited = Invitation.query(cs.getEm()).count() > 0;
            // no assets can be registered before a sector is enabled: required, so it cannot be skipped
            if (access.can("SECTOR_MANAGE")) {
                boolean enabled = !sectors.enabledCodes().isEmpty();
                steps.add(new Step(SECTORS, "ORGANISATION", enabled, false, true, false));
            }
            steps.add(orgStep(ORGANISATION_DETAILS, details, orgSkipped));
            steps.add(orgStep(BRANCHES, branches, orgSkipped));
            steps.add(orgStep(INVITE_USERS, invited, orgSkipped));
        }
        long done = steps.stream().filter(Step::done).count();
        boolean finished = steps.stream().allMatch(s -> s.done() || s.skipped());
        return new Progress(steps, (int) Math.round(done * 100.0 / steps.size()), finished);
    }

    /**
     * Skips a step, resumes it ({@code OPEN}), or confirms the branch review ({@code DONE}, branches only). 404
     * {@code STEP_NOT_FOUND} for a step the person does not have; 409 {@code STEP_REQUIRED} to skip a required one.
     */
    @Transactional
    public Progress update(String key, StepState state) {
        Step step = progress().steps().stream().filter(s -> s.key().equals(key)).findFirst()
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Setup step not found: " + key, "STEP_NOT_FOUND"));
        if (state == StepState.SKIPPED && !step.skippable()) {
            throw new ApiError(HttpStatus.CONFLICT, "This step is required by your organisation.", "STEP_REQUIRED");
        }
        if (state == StepState.DONE && !BRANCHES.equals(key)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This step is done once its information is saved.", "STEP_NOT_MARKABLE");
        }
        if (USER_STEPS.contains(key)) {
            me.setSetupStepSkipped(key, state == StepState.SKIPPED);
        } else {
            Organisation organisation = cs.getById(Organisation.class, RequestContext.current().organisationId());
            ObjectNode node = read(organisation.getSetupProgress());
            if (state == StepState.DONE) node.put("branchesReviewed", true);
            else {
                if (BRANCHES.equals(key)) node.remove("branchesReviewed");
                setSkipped(node, key, state == StepState.SKIPPED);
            }
            organisation.setSetupProgress(JSON.writeValueAsString(node));
            cs.save(organisation);
            cs.flush();
        }
        return progress();
    }

    /** Adds or removes {@code key} in the {@code skipped} list of a setup-progress document. */
    public static void setSkipped(ObjectNode node, String key, boolean skipped) {
        Set<String> keys = new TreeSet<>(skipped(node));
        if (skipped) keys.add(key);
        else keys.remove(key);
        ArrayNode list = node.putArray("skipped");
        keys.forEach(list::add);
    }

    public static ObjectNode read(String json) {
        try {
            if (json != null && JSON.readTree(json) instanceof ObjectNode object) return object;
        } catch (RuntimeException ignored) {
            // a damaged document starts again empty
        }
        return JSON.createObjectNode();
    }

    public static String write(ObjectNode node) {
        return JSON.writeValueAsString(node);
    }

    private static Set<String> skipped(ObjectNode node) {
        Set<String> keys = new HashSet<>();
        node.path("skipped").forEach(k -> keys.add(k.asString()));
        return keys;
    }

    private static Step userStep(String key, boolean done, boolean required, Set<String> skipped) {
        return new Step(key, "USER", done, !done && !required && skipped.contains(key), required, !required);
    }

    private static Step orgStep(String key, boolean done, Set<String> skipped) {
        return new Step(key, "ORGANISATION", done, !done && skipped.contains(key), false, true);
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }
}
