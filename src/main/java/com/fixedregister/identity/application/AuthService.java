package com.fixedregister.identity.application;

import com.fixedregister.access.domain.Membership;
import com.fixedregister.audit.application.AuditService;
import com.fixedregister.config.TenantSession;
import com.fixedregister.exception.ApiError;
import com.fixedregister.exception.RateLimited;
import com.fixedregister.factory.CrudService;
import com.fixedregister.identity.api.AuthRecords.*;
import com.fixedregister.identity.domain.AppUser;
import com.fixedregister.identity.domain.EmailToken;
import com.fixedregister.identity.domain.RefreshToken;
import com.fixedregister.identity.domain.UserIdentity;
import com.fixedregister.notification.Mailer;
import com.fixedregister.organisation.application.BranchService;
import com.fixedregister.organisation.application.OrganisationService;
import com.fixedregister.organisation.domain.Branch;
import com.fixedregister.organisation.domain.Organisation;
import com.fixedregister.reference.application.ReferenceService;
import com.fixedregister.reference.domain.Role;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Sign-up, sign-in, refresh, sign-out, organisation switch and email verification.
 * <p>
 * These run in the system context (no tenant is bound when the transaction starts), so each one binds the
 * organisation and person it acts on with {@link TenantSession#bind} before touching tenant tables.
 */
@Service
public class AuthService {
    static final int MAX_FAILED_LOGINS = 10;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);
    static final Duration VERIFY_TTL = Duration.ofHours(24);
    static final int MAX_CODE_ATTEMPTS = 5;
    static final int MAX_EMAILS_PER_WINDOW = 3;
    static final Duration EMAIL_WINDOW = Duration.ofMinutes(15);

    private final CrudService cs;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final TokenService tokens;
    private final SessionViews sessions;
    private final OrganisationService organisations;
    private final BranchService branches;
    private final ReferenceService reference;
    private final AuditService audit;
    private final Mailer mailer;
    /** Compared against when the email is unknown, so a wrong email takes as long as a wrong password. */
    private final String dummyHash;

    public AuthService(CrudService cs, PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy,
                       TokenService tokens, SessionViews sessions, OrganisationService organisations,
                       BranchService branches, ReferenceService reference, AuditService audit, Mailer mailer) {
        this.cs = cs;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.tokens = tokens;
        this.sessions = sessions;
        this.organisations = organisations;
        this.branches = branches;
        this.reference = reference;
        this.audit = audit;
        this.mailer = mailer;
        this.dummyHash = passwordEncoder.encode(JavaUtils.generateRandomToken());
    }

    /** The outcome of a sign-in: what the client gets, and the refresh token for its cookie. */
    public record SignedIn(AuthResponse response, String refreshToken) {
    }

    // ---- sign-up

    /**
     * Creates the person, their organisation (with a new code), a default Head office branch named after the
     * organisation, the Owner membership and an audit entry, in one transaction; then sends the verification email
     * and signs the person straight in.
     */
    @Transactional
    public SignedIn signup(SignupRequest request, HttpServletRequest http) {
        String email = normaliseEmail(request.email());
        passwordPolicy.check(request.password());
        String regionCode = request.regionCode().trim().toUpperCase(Locale.ROOT);
        if (!reference.regionExists(regionCode)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a valid region.", "REGION_INVALID");
        }
        if (AppUser.query(cs.getEm()).where(AppUser._email, email).count() > 0) {
            throw new ApiError(HttpStatus.CONFLICT, "An account with this email already exists. Sign in instead.", "EMAIL_TAKEN");
        }

        UUID organisationId = JavaUtils.genId();
        AppUser user = new AppUser();
        UUID userId = user.ensureId();
        // the new organisation is this transaction's tenant from here on
        TenantSession.bind(cs.getEm(), organisationId, userId);

        user.setEmail(email);
        user.setFullName(JavaUtils.trimToNull(request.fullName()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        cs.save(user);

        UserIdentity identity = new UserIdentity();
        identity.setUserId(userId);
        identity.setProvider(UserIdentity.Provider.PASSWORD);
        identity.setProviderSubject(userId.toString());
        identity.setProviderEmail(email);
        cs.save(identity);
        cs.flush();

        String organisationName = request.organisationName().trim();
        Organisation organisation = organisations.createForSignup(organisationId, organisationName, regionCode);

        Branch head = new Branch();
        head.setOrganisationId(organisationId);
        head.setName(organisationName);
        head.setType(Branch.Type.HEAD_OFFICE);
        head.setRegionCode(regionCode);
        branches.placeInTree(head, null);
        cs.save(head);

        Membership owner = new Membership();
        owner.setOrganisationId(organisationId);
        owner.setUserId(userId);
        owner.setRoleCode(Role.OWNER);
        owner.setHomeBranchId(head.getId());
        owner.setBranchScope(Membership.BranchScope.ALL);
        owner.setJoinedAt(AppTime.now());
        cs.save(owner);
        cs.flush();

        audit.record(organisationId, userId, "ORGANISATION_CREATED", "organisation", organisation.getId(),
                Map.of("name", organisationName, "code", organisation.getCode(), "regionCode", regionCode));
        sendVerification(user);

        return signIn(user, owner, List.of("pwd"), AppTime.now().toInstant(), http);
    }

    // ---- sign-in

    @Transactional(noRollbackFor = ApiError.class)
    public SignedIn login(LoginRequest request, HttpServletRequest http) {
        String email = normaliseEmail(request.email());
        AppUser user = AppUser.query(cs.getEm()).where(AppUser._email, email).execute();
        OffsetDateTime now = AppTime.now();

        if (user == null || user.getPasswordHash() == null) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw invalidCredentials();
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new RateLimited("Too many failed sign-ins. Try again in a few minutes.",
                    Duration.between(now, user.getLockedUntil()).toSeconds());
        }
        if (user.getStatus() == AppUser.Status.DISABLED) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw invalidCredentials();
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            int failures = user.getFailedLogins() + 1;
            if (failures >= MAX_FAILED_LOGINS) {
                user.setFailedLogins(0);
                user.setLockedUntil(now.plus(LOCK_DURATION));
            } else {
                user.setFailedLogins(failures);
            }
            cs.save(user);
            throw invalidCredentials();
        }
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        cs.save(user);

        Membership membership = chooseMembership(user);
        TenantSession.bind(cs.getEm(), membership.getOrganisationId(), user.getId());
        audit.record(membership.getOrganisationId(), user.getId(), "SIGN_IN", "app_user", user.getId(), null);
        return signIn(user, membership, List.of("pwd"), now.toInstant(), http);
    }

    /**
     * The organisation a sign-in lands in: the one of the person's latest session if they are still an active member
     * there, otherwise the membership they joined first. Suspended organisations are skipped.
     */
    Membership chooseMembership(AppUser user) {
        // memberships in every organisation are readable through the own_memberships policy once the user is bound
        TenantSession.bind(cs.getEm(), null, user.getId());
        List<Membership> memberships = Membership.query(cs.getEm())
                .where(Membership._userId, user.getId())
                .andWhere(Membership._status, Membership.Status.ACTIVE)
                .orderByAsc(Membership._joinedAt)
                .list();
        List<UUID> activeOrganisations = organisations.byIds(memberships.stream().map(Membership::getOrganisationId).toList())
                .stream().filter(o -> o.getStatus() == Organisation.Status.ACTIVE).map(Organisation::getId).toList();
        List<Membership> usable = memberships.stream().filter(m -> activeOrganisations.contains(m.getOrganisationId())).toList();
        if (usable.isEmpty()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Your account is not part of an active organisation.", "NO_ORGANISATION");
        }
        RefreshToken latest = RefreshToken.query(cs.getEm())
                .where(RefreshToken._userId, user.getId())
                .orderByDesc(RefreshToken._createdAt)
                .limit(1)
                .execute();
        if (latest != null) {
            for (Membership m : usable) {
                if (m.getOrganisationId().equals(latest.getOrganisationId())) return m;
            }
        }
        return usable.getFirst();
    }

    // ---- refresh, sign-out, switch

    /** Rotates the refresh token and issues a new access token, with the membership's current role. */
    @Transactional(noRollbackFor = ApiError.class)
    public SignedIn refresh(String rawRefreshToken, HttpServletRequest http) {
        RefreshToken token = tokens.lockForRotation(rawRefreshToken);
        TenantSession.bind(cs.getEm(), token.getOrganisationId(), token.getUserId());
        if (token.getRevokedAt() != null) {
            if (token.getReplacedById() != null) {
                // an already-rotated token came back: it was copied, so end every session of this sign-in
                tokens.revokeFamily(token.getFamilyId());
                audit.record(token.getOrganisationId(), token.getUserId(), "REFRESH_TOKEN_REUSED", "app_user", token.getUserId(), null);
            }
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Your session has ended. Sign in again.", "REFRESH_INVALID");
        }
        if (!token.getExpiresAt().isAfter(AppTime.now())) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Your session has ended. Sign in again.", "REFRESH_INVALID");
        }
        AppUser user = cs.getById(AppUser.class, token.getUserId());
        Membership membership = activeMembership(token.getOrganisationId(), user.getId());
        if (user.getStatus() != AppUser.Status.ACTIVE || membership == null) {
            tokens.revokeFamily(token.getFamilyId());
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Your session has ended. Sign in again.", "REFRESH_INVALID");
        }
        TokenService.Issued issued = tokens.rotate(token, membership, http);
        cs.flush();
        return new SignedIn(response(issued, sessions.build(user, membership)), issued.refreshToken());
    }

    /** Revokes the session the refresh cookie belongs to (its whole family). */
    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null) return;
        RefreshToken token = RefreshToken.query(cs.getEm())
                .where(RefreshToken._tokenHash, JavaUtils.sha256(rawRefreshToken))
                .execute();
        if (token != null) tokens.revokeFamily(token.getFamilyId());
    }

    /**
     * Tokens for another organisation the person belongs to. Runs in the system context (see
     * {@link com.fixedregister.config.SystemContext}); the current session's refresh token, when its cookie came
     * along, is rotated into the new organisation so the sign-in stays one session.
     */
    @Transactional
    public SignedIn switchOrganisation(UUID userId, UUID organisationId, List<String> amr, Instant authTime,
                                       String rawRefreshToken, HttpServletRequest http) {
        TenantSession.bind(cs.getEm(), organisationId, userId);
        Organisation organisation = cs.findById(Organisation.class, organisationId).orElse(null);
        Membership membership = activeMembership(organisationId, userId);
        if (organisation == null || membership == null) {
            // not a member: the same answer as an organisation that does not exist
            throw new ApiError(HttpStatus.NOT_FOUND, "Organisation not found", "NOT_FOUND");
        }
        if (organisation.getStatus() != Organisation.Status.ACTIVE) {
            throw new ApiError(HttpStatus.FORBIDDEN, "This organisation is suspended.", "ORGANISATION_SUSPENDED");
        }
        AppUser user = cs.getById(AppUser.class, userId);
        TokenService.Issued issued = null;
        if (rawRefreshToken != null) {
            RefreshToken current = RefreshToken.query(cs.getEm())
                    .where(RefreshToken._tokenHash, JavaUtils.sha256(rawRefreshToken))
                    .forUpdate()
                    .execute();
            if (current != null && current.getUserId().equals(userId) && current.isActive(AppTime.now())) {
                issued = tokens.rotate(current, membership, http);
            }
        }
        if (issued == null) issued = tokens.start(membership, amr, authTime == null ? AppTime.now().toInstant() : authTime, http);
        audit.record(organisationId, userId, "ORGANISATION_SWITCHED", "organisation", organisationId, null);
        cs.flush();
        return new SignedIn(response(issued, sessions.build(user, membership)), issued.refreshToken());
    }

    // ---- email verification

    /** Confirms the email with the 6-digit code or the link token. */
    @Transactional(noRollbackFor = ApiError.class)
    public void verifyEmail(UUID userId, VerifyEmailRequest request) {
        AppUser user = cs.getById(AppUser.class, userId);
        if (user.isEmailVerified()) return;
        OffsetDateTime now = AppTime.now();
        if (JavaUtils.trimToNull(request.token()) != null) {
            EmailToken token = EmailToken.query(cs.getEm())
                    .where(EmailToken._tokenHash, JavaUtils.sha256(request.token().trim()))
                    .andWhere(EmailToken._purpose, EmailToken.Purpose.VERIFY)
                    .execute();
            if (token == null || !token.getUserId().equals(userId) || !token.isUsable(now)) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "This link is no longer valid. Ask for a new one.", "CODE_INVALID");
            }
            markVerified(user, token, now);
            return;
        }
        String code = JavaUtils.trimToNull(request.code());
        if (code == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the code from the email.", "CODE_REQUIRED");
        }
        EmailToken token = EmailToken.query(cs.getEm())
                .where(EmailToken._userId, userId)
                .andWhere(EmailToken._purpose, EmailToken.Purpose.VERIFY)
                .andWhereIsNull(EmailToken._usedAt)
                .andWhere(EmailToken._expiresAt, ">", now)
                .orderByDesc(EmailToken._createdAt)
                .limit(1)
                .execute();
        if (token == null || token.getAttempts() >= MAX_CODE_ATTEMPTS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This code is no longer valid. Ask for a new one.", "CODE_INVALID");
        }
        if (!JavaUtils.constantTimeEquals(token.getCodeHash(), codeHash(token.getId(), code))) {
            token.setAttempts(token.getAttempts() + 1);
            cs.save(token);
            throw new ApiError(HttpStatus.BAD_REQUEST, "That code is not right. Check the email and try again.", "CODE_INVALID");
        }
        markVerified(user, token, now);
    }

    @Transactional
    public void resendVerification(UUID userId) {
        AppUser user = cs.getById(AppUser.class, userId);
        if (user.isEmailVerified()) return;
        long recent = EmailToken.query(cs.getEm())
                .where(EmailToken._userId, userId)
                .andWhere(EmailToken._purpose, EmailToken.Purpose.VERIFY)
                .andWhere(EmailToken._createdAt, ">", AppTime.now().minus(EMAIL_WINDOW))
                .count();
        if (recent >= MAX_EMAILS_PER_WINDOW) {
            throw new RateLimited("You've asked for several codes. Wait a few minutes and try again.", EMAIL_WINDOW.toSeconds());
        }
        sendVerification(user);
    }

    private void markVerified(AppUser user, EmailToken token, OffsetDateTime now) {
        token.setUsedAt(now);
        cs.save(token);
        user.setEmailVerifiedAt(now);
        cs.save(user);
        // other outstanding verification codes stop working
        cs.sql("UPDATE email_token SET used_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE user_id = :user AND purpose = 'VERIFY' AND used_at IS NULL")
                .param("user", user.getId())
                .update();
    }

    private void sendVerification(AppUser user) {
        String code = JavaUtils.getOtp();
        String link = JavaUtils.generateRandomToken();
        EmailToken token = new EmailToken();
        UUID id = token.ensureId();
        token.setUserId(user.getId());
        token.setPurpose(EmailToken.Purpose.VERIFY);
        token.setTokenHash(JavaUtils.sha256(link));
        token.setCodeHash(codeHash(id, code));
        token.setExpiresAt(AppTime.now().plus(VERIFY_TTL));
        cs.save(token);
        mailer.sendEmailVerification(user.getEmail(), user.getFullName(), code, link);
    }

    // ---- helpers

    private SignedIn signIn(AppUser user, Membership membership, List<String> amr, Instant authTime, HttpServletRequest http) {
        TokenService.Issued issued = tokens.start(membership, amr, authTime, http);
        cs.flush();
        return new SignedIn(response(issued, sessions.build(user, membership)), issued.refreshToken());
    }

    private Membership activeMembership(UUID organisationId, UUID userId) {
        Membership membership = Membership.query(cs.getEm())
                .where(Membership._organisationId, organisationId)
                .andWhere(Membership._userId, userId)
                .execute();
        return membership != null && membership.isActive() ? membership : null;
    }

    private static AuthResponse response(TokenService.Issued issued, SessionView session) {
        return new AuthResponse(issued.accessToken(), "Bearer", issued.expiresIn(), session);
    }

    private static String codeHash(UUID tokenId, String code) {
        return JavaUtils.sha256(tokenId + ":" + code);
    }

    static String normaliseEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static ApiError invalidCredentials() {
        return new ApiError(HttpStatus.UNAUTHORIZED, "The email or password is not right.", "INVALID_CREDENTIALS");
    }
}
