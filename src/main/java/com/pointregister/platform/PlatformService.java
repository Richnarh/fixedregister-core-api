package com.pointregister.platform;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.config.TenantSession;
import com.pointregister.identity.application.JwtService;
import com.pointregister.platform.PlatformAuthService.PlatformAdmin;
import com.pointregister.records.PagedResult;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The platform console: the organisation list, verification review, suspension and support sessions. Everything
 * except the support token runs on the {@code asset_platform} connection ({@link PlatformDb}), which cannot read tenant
 * data. Starting a support session also writes to the organisation's own audit log, on the API's connection with the
 * organisation bound (as support sessions themselves run).
 */
@Service
public class PlatformService {
    static final Duration SUPPORT_TOKEN_TTL = Duration.ofMinutes(15);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PlatformDb db;
    private final PlatformAudit audit;
    private final JwtService jwt;
    private final Uploads uploads;
    private final CrudService cs;
    private final TransactionTemplate appTx;
    private final com.pointregister.sync.application.AppVersionPolicy appVersions;
    private final String defaultMinAppVersion;

    public PlatformService(PlatformDb db, PlatformAudit audit, JwtService jwt, Uploads uploads, CrudService cs,
                           PlatformTransactionManager tm, com.pointregister.sync.application.AppVersionPolicy appVersions,
                           @org.springframework.beans.factory.annotation.Value("${pointregister.mobile.min-app-version:1.0.0}")
                           String defaultMinAppVersion) {
        this.appVersions = appVersions;
        this.defaultMinAppVersion = defaultMinAppVersion;
        this.db = db;
        this.audit = audit;
        this.jwt = jwt;
        this.uploads = uploads;
        this.cs = cs;
        this.appTx = new TransactionTemplate(tm);
    }

    public record OrganisationRow(UUID id, String code, String name, String regionCode, String city, OffsetDateTime createdAt,
                                  int memberCount, String verificationStatus, String status) {
    }

    public record DocumentRow(UUID id, String type, OffsetDateTime submittedAt, String decision, String note, String url) {
    }

    public record GrantRow(UUID id, String reason, String access, OffsetDateTime startsAt, OffsetDateTime expiresAt, boolean forAnyAdmin) {
    }

    public record SupportSession(String accessToken, String tokenType, long expiresIn, UUID organisationId, String access) {
    }

    /** The mobile app's settings: the oldest version still supported (null: the server's default applies). */
    public record MobileSettings(String minAppVersion, String defaultMinAppVersion, OffsetDateTime updatedAt, String updatedBy) {
    }

    public record AuditRow(UUID id, OffsetDateTime occurredAt, UUID adminId, String action, UUID organisationId, String details,
                           String ip) {
    }

    // ---- organisations

    public PagedResult<OrganisationRow> organisations(int page, int size, String search, String status, String verification) {
        StringBuilder where = new StringBuilder(" WHERE true");
        List<Object> args = new ArrayList<>();
        String q = JavaUtils.trimToNull(search);
        if (q != null) {
            where.append(" AND (lower(name) LIKE ? OR lower(code) LIKE ?)");
            String like = "%" + q.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            args.add(like);
            args.add(like);
        }
        if (JavaUtils.trimToNull(status) != null) {
            where.append(" AND status = ?");
            args.add(status.trim().toUpperCase(Locale.ROOT));
        }
        if (JavaUtils.trimToNull(verification) != null) {
            where.append(" AND verification_status = ?");
            args.add(verification.trim().toUpperCase(Locale.ROOT));
        }
        int pageSize = Math.clamp(size, 1, 100);
        int pageNumber = Math.max(page, 0);
        return db.inTransaction(jdbc -> {
            Long total = jdbc.queryForObject("SELECT count(*) FROM organisation" + where, Long.class, args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add((long) pageNumber * pageSize);
            List<OrganisationRow> rows = jdbc.query("""
                            SELECT id, code, name, region_code, city, created_at, member_count, verification_status, status
                            FROM organisation""" + where + " ORDER BY created_at DESC, id LIMIT ? OFFSET ?",
                    (rs, i) -> new OrganisationRow((UUID) rs.getObject("id"), rs.getString("code"), rs.getString("name"),
                            rs.getString("region_code"), rs.getString("city"), rs.getObject("created_at", OffsetDateTime.class),
                            rs.getInt("member_count"), rs.getString("verification_status"), rs.getString("status")),
                    pageArgs.toArray());
            long count = total == null ? 0 : total;
            return new PagedResult<>(rows, pageNumber, pageSize, count, (int) Math.ceil((double) count / pageSize));
        });
    }

    public List<DocumentRow> documents(PlatformAdmin admin, UUID organisationId, HttpServletRequest http) {
        requireOrganisation(organisationId);
        return db.inTransaction(jdbc -> {
            audit.write(jdbc, admin.id(), "VERIFICATION_DOCUMENTS_VIEWED", organisationId, null, http);
            return jdbc.query("""
                        SELECT id, type, submitted_at, decision, note, storage_key FROM verification_document
                        WHERE organisation_id = ? ORDER BY submitted_at DESC""",
                (rs, i) -> new DocumentRow((UUID) rs.getObject("id"), rs.getString("type"),
                        rs.getObject("submitted_at", OffsetDateTime.class), rs.getString("decision"), rs.getString("note"),
                        uploads.downloadUrl(rs.getString("storage_key"))),
                organisationId);
        });
    }

    /** One organisation, as the console shows it; viewing it is logged. */
    public OrganisationRow view(PlatformAdmin admin, UUID organisationId, HttpServletRequest http) {
        OrganisationRow row = organisation(organisationId);
        db.inTransaction(jdbc -> {
            audit.write(jdbc, admin.id(), "ORGANISATION_VIEWED", organisationId, null, http);
            return null;
        });
        return row;
    }

    /** Approves the organisation's verification; its undecided documents are approved with it. */
    public OrganisationRow verify(PlatformAdmin admin, UUID organisationId, String note, HttpServletRequest http) {
        return decide(admin, organisationId, "VERIFIED", "APPROVED", note, http);
    }

    /** Rejects the organisation's verification (a note saying why is required); it may submit again. */
    public OrganisationRow reject(PlatformAdmin admin, UUID organisationId, String note, HttpServletRequest http) {
        if (JavaUtils.trimToNull(note) == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the verification is rejected.", "NOTE_REQUIRED");
        }
        return decide(admin, organisationId, "REJECTED", "REJECTED", note, http);
    }

    private OrganisationRow decide(PlatformAdmin admin, UUID organisationId, String status, String decision, String note,
                                   HttpServletRequest http) {
        requireOrganisation(organisationId);
        db.inTransaction(jdbc -> {
            String current = jdbc.queryForObject("SELECT verification_status FROM organisation WHERE id = ? FOR UPDATE", String.class, organisationId);
            if (!"PENDING".equals(current)) {
                throw new ApiError(HttpStatus.CONFLICT, "Only a pending verification can be decided (it is " + current + ").", "NOT_PENDING");
            }
            jdbc.update("UPDATE organisation SET verification_status = ?, updated_at = now(), updated_by = ?, version = version + 1 WHERE id = ?",
                    status, "platform:" + admin.email(), organisationId);
            jdbc.update("""
                            UPDATE verification_document SET decision = ?, note = ?, reviewed_by = ?, updated_at = now(), updated_by = ?,
                                   version = version + 1
                            WHERE organisation_id = ? AND decision IS NULL""",
                    decision, JavaUtils.trimToNull(note), admin.id(), "platform:" + admin.email(), organisationId);
            audit.write(jdbc, admin.id(), "VERIFICATION_" + decision, organisationId, note == null ? null : Map.of("note", note.trim()), http);
            return null;
        });
        return organisation(organisationId);
    }

    /** Suspends an organisation: its people are refused (ORGANISATION_SUSPENDED); its data is untouched. */
    public OrganisationRow setStatus(PlatformAdmin admin, UUID organisationId, boolean suspend, String reason, HttpServletRequest http) {
        requireOrganisation(organisationId);
        if (suspend && JavaUtils.trimToNull(reason) == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the organisation is suspended.", "REASON_REQUIRED");
        }
        db.inTransaction(jdbc -> {
            jdbc.update("UPDATE organisation SET status = ?, updated_at = now(), updated_by = ?, version = version + 1 WHERE id = ?",
                    suspend ? "SUSPENDED" : "ACTIVE", "platform:" + admin.email(), organisationId);
            audit.write(jdbc, admin.id(), suspend ? "ORGANISATION_SUSPENDED" : "ORGANISATION_REACTIVATED", organisationId,
                    reason == null ? null : Map.of("reason", reason.trim()), http);
            return null;
        });
        return organisation(organisationId);
    }

    public OrganisationRow organisation(UUID organisationId) {
        return db.inTransaction(jdbc -> jdbc.query("""
                        SELECT id, code, name, region_code, city, created_at, member_count, verification_status, status
                        FROM organisation WHERE id = ?""",
                (rs, i) -> new OrganisationRow((UUID) rs.getObject("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("region_code"), rs.getString("city"), rs.getObject("created_at", OffsetDateTime.class),
                        rs.getInt("member_count"), rs.getString("verification_status"), rs.getString("status")),
                organisationId).stream().findFirst()
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Organisation not found", "NOT_FOUND")));
    }

    private void requireOrganisation(UUID organisationId) {
        organisation(organisationId);
    }

    // ---- support

    /** The organisation's active grants this admin may use. */
    public List<GrantRow> grants(PlatformAdmin admin, UUID organisationId, HttpServletRequest http) {
        requireOrganisation(organisationId);
        return db.inTransaction(jdbc -> {
            audit.write(jdbc, admin.id(), "SUPPORT_GRANTS_VIEWED", organisationId, null, http);
            return jdbc.query("""
                        SELECT id, reason, access, starts_at, expires_at, platform_admin_id FROM support_grant
                        WHERE organisation_id = ? AND revoked_at IS NULL AND starts_at <= now() AND expires_at > now()
                          AND (platform_admin_id IS NULL OR platform_admin_id = ?)
                        ORDER BY expires_at DESC""",
                (rs, i) -> new GrantRow((UUID) rs.getObject("id"), rs.getString("reason"), rs.getString("access"),
                        rs.getObject("starts_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getObject("platform_admin_id") == null),
                organisationId, admin.id());
        });
    }

    /**
     * Starts a support session from an active grant this admin may use: a support token (at most 15 minutes, never past
     * the grant) for that organisation. Logged in the platform's and in the organisation's audit logs.
     */
    public SupportSession startSupport(PlatformAdmin admin, UUID grantId, HttpServletRequest http) {
        Map<String, Object> grant = db.inTransaction(jdbc -> jdbc.queryForList("""
                        SELECT organisation_id, access, expires_at FROM support_grant
                        WHERE id = ? AND revoked_at IS NULL AND starts_at <= now() AND expires_at > now()
                          AND (platform_admin_id IS NULL OR platform_admin_id = ?)""", grantId, admin.id())
                .stream().findFirst().orElse(null));
        if (grant == null) throw new ApiError(HttpStatus.NOT_FOUND, "No active support grant with this id for you.", "NOT_FOUND");
        UUID organisationId = (UUID) grant.get("organisation_id");
        boolean write = "WRITE".equals(grant.get("access"));
        Instant expires = toInstant(grant.get("expires_at"));
        Duration ttl = Duration.between(Instant.now(), expires).compareTo(SUPPORT_TOKEN_TTL) < 0
                ? Duration.between(Instant.now(), expires) : SUPPORT_TOKEN_TTL;
        String status = organisation(organisationId).status();
        if (!"ACTIVE".equals(status)) throw new ApiError(HttpStatus.CONFLICT, "The organisation is suspended.", "ORGANISATION_SUSPENDED");

        db.inTransaction(jdbc -> {
            audit.write(jdbc, admin.id(), "SUPPORT_SESSION_STARTED", organisationId, Map.of("grantId", grantId.toString()), http);
            return null;
        });
        // the organisation's own log, written as support sessions run: as the app, with the organisation bound
        appTx.executeWithoutResult(s -> {
            TenantSession.bind(cs.getEm(), organisationId, null);
            cs.sql("""
                            INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type, entity_id,
                                                   changes, ip, user_agent, request_id)
                            VALUES (:id, :org, :at, 'PLATFORM_ADMIN', :admin, 'SUPPORT_SESSION_STARTED', 'support_grant', :grant,
                                    CAST(:changes AS jsonb), :ip, :ua, :rid)""")
                    .param("id", JavaUtils.genId())
                    .param("org", organisationId)
                    .param("at", AppTime.now())
                    .param("admin", admin.id())
                    .param("grant", grantId)
                    .param("changes", JSON.writeValueAsString(Map.of("admin", admin.email(), "access", write ? "WRITE" : "READ")))
                    .param("ip", http.getRemoteAddr())
                    .param("ua", http.getHeader("User-Agent"))
                    .param("rid", (String) http.getAttribute("requestId"))
                    .update();
        });
        String token = jwt.issueSupport(admin.id(), admin.email(), organisationId, grantId, write, ttl);
        return new SupportSession(token, "Bearer", ttl.toSeconds(), organisationId, write ? "WRITE" : "READ");
    }

    public PagedResult<AuditRow> auditLog(int page, int size, UUID organisationId) {
        int pageSize = Math.clamp(size, 1, 200);
        int pageNumber = Math.max(page, 0);
        return db.inTransaction(jdbc -> {
            String where = organisationId == null ? "" : " WHERE organisation_id = ?";
            Object[] args = organisationId == null ? new Object[0] : new Object[]{organisationId};
            Long total = jdbc.queryForObject("SELECT count(*) FROM platform_audit_log" + where, Long.class, args);
            List<Object> pageArgs = new ArrayList<>(Arrays.asList(args));
            pageArgs.add(pageSize);
            pageArgs.add((long) pageNumber * pageSize);
            List<AuditRow> rows = jdbc.query("SELECT id, occurred_at, admin_id, action, organisation_id, details::text AS details, ip "
                            + "FROM platform_audit_log" + where + " ORDER BY occurred_at DESC, id LIMIT ? OFFSET ?",
                    (rs, i) -> new AuditRow((UUID) rs.getObject("id"), rs.getObject("occurred_at", OffsetDateTime.class),
                            (UUID) rs.getObject("admin_id"), rs.getString("action"), (UUID) rs.getObject("organisation_id"),
                            rs.getString("details"), rs.getString("ip")),
                    pageArgs.toArray());
            long count = total == null ? 0 : total;
            return new PagedResult<>(rows, pageNumber, pageSize, count, (int) Math.ceil((double) count / pageSize));
        });
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Timestamp t) return t.toInstant();
        if (value instanceof OffsetDateTime o) return o.toInstant();
        throw new IllegalStateException("Unexpected time " + value);
    }

    // ---- sector releases

    /** A sector as the console lists it: its release, current template version and pilot organisations. */
    public record SectorRow(String code, String name, String release, int templateVersion, List<PilotRow> pilots) {
    }

    public record PilotRow(UUID organisationId, String code, String name, String note, OffsetDateTime since) {
    }

    /** Every sector with its pilots (a sector in PILOT may be enabled only by these). */
    public List<SectorRow> sectors() {
        return db.inTransaction(jdbc -> {
            Map<String, List<PilotRow>> pilots = new HashMap<>();
            jdbc.query("""
                            SELECT p.sector_code, o.id, o.code, o.name, p.note, p.created_at
                            FROM sector_pilot p JOIN organisation o ON o.id = p.organisation_id
                            WHERE p.deleted_at IS NULL ORDER BY o.name""",
                    rs -> {
                        pilots.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new PilotRow((UUID) rs.getObject(2), rs.getString(3),
                                rs.getString(4), rs.getString(5), rs.getObject(6, OffsetDateTime.class)));
                    });
            return jdbc.query("""
                            SELECT s.code, s.name, s.release,
                                   COALESCE((SELECT max(t.template_version) FROM sector_template t WHERE t.sector_code = s.code AND t.is_current), 0)
                            FROM sector s WHERE s.is_active AND s.deleted_at IS NULL ORDER BY s.sort_order, s.code""",
                    (rs, i) -> new SectorRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                            pilots.getOrDefault(rs.getString(1), List.of())));
        });
    }

    /** Puts the organisation on the sector's pilot list. 404 {@code SECTOR_NOT_FOUND}, {@code ORGANISATION_NOT_FOUND}. */
    public List<SectorRow> addPilot(PlatformAdmin admin, String sectorCode, UUID organisationId, String note, HttpServletRequest http) {
        String code = sector(sectorCode);
        requireOrganisation(organisationId);
        String n = JavaUtils.trimToNull(note);
        if (n != null && n.length() > 300) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 300 characters.", "NOTE_TOO_LONG");
        db.inTransaction(jdbc -> {
            jdbc.update("""
                            INSERT INTO sector_pilot (id, organisation_id, sector_code, note, created_at, created_by)
                            VALUES (?, ?, ?, ?, now(), ?) ON CONFLICT (organisation_id, sector_code) DO NOTHING""",
                    JavaUtils.genId(), organisationId, code, n, "platform:" + admin.email());
            audit.write(jdbc, admin.id(), "SECTOR_PILOT_ADDED", organisationId, Map.of("sector", code), http);
            return null;
        });
        return sectors();
    }

    /** Takes the organisation off the pilot list (a sector it enabled stays enabled). */
    public List<SectorRow> removePilot(PlatformAdmin admin, String sectorCode, UUID organisationId, HttpServletRequest http) {
        String code = sector(sectorCode);
        db.inTransaction(jdbc -> {
            int n = jdbc.update("DELETE FROM sector_pilot WHERE organisation_id = ? AND sector_code = ?", organisationId, code);
            if (n == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Not on the pilot list", "PILOT_NOT_FOUND");
            audit.write(jdbc, admin.id(), "SECTOR_PILOT_REMOVED", organisationId, Map.of("sector", code), http);
            return null;
        });
        return sectors();
    }

    private String sector(String sectorCode) {
        String code = sectorCode == null ? "" : sectorCode.trim().toUpperCase(Locale.ROOT);
        Integer n = db.inTransaction(jdbc -> jdbc.queryForObject("SELECT count(*) FROM sector WHERE code = ? AND deleted_at IS NULL",
                Integer.class, code));
        if (n == null || n == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Sector not found", "SECTOR_NOT_FOUND");
        return code;
    }

    // ---- the mobile app

    /** The oldest app version still supported, as set here. */
    public MobileSettings mobileSettings() {
        return db.inTransaction(jdbc -> mobileSettings(jdbc));
    }

    /**
     * Sets the oldest app version still supported: requests of an older app answer 426 UPGRADE_REQUIRED (within a minute).
     * Blank clears it (the server's default applies). 400 {@code APP_VERSION_INVALID}.
     */
    public MobileSettings setMinAppVersion(PlatformAdmin admin, String version, HttpServletRequest http) {
        String v = JavaUtils.trimToNull(version);
        if (v != null && !com.pointregister.sync.application.SyncRules.validVersion(v)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A version is like 1.4.2.", "APP_VERSION_INVALID");
        }
        MobileSettings out = db.inTransaction(jdbc -> {
            String before = jdbc.query("SELECT value FROM platform_setting WHERE key = ?", rs -> rs.next() ? rs.getString(1) : null,
                    com.pointregister.sync.application.AppVersionPolicy.KEY);
            if (v == null) {
                jdbc.update("DELETE FROM platform_setting WHERE key = ?", com.pointregister.sync.application.AppVersionPolicy.KEY);
            } else {
                jdbc.update("""
                                INSERT INTO platform_setting (key, value, updated_at, updated_by) VALUES (?, ?, now(), ?)
                                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now(), updated_by = EXCLUDED.updated_by""",
                        com.pointregister.sync.application.AppVersionPolicy.KEY, v, "platform:" + admin.email());
            }
            java.util.Map<String, Object> details = new java.util.LinkedHashMap<>();
            details.put("from", before);
            details.put("to", v);
            audit.write(jdbc, admin.id(), "MOBILE_MIN_VERSION_SET", null, details, http);
            return mobileSettings(jdbc);
        });
        appVersions.refresh();
        return out;
    }

    private MobileSettings mobileSettings(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        return jdbc.query("SELECT value, updated_at, updated_by FROM platform_setting WHERE key = ?",
                rs -> rs.next() ? new MobileSettings(rs.getString(1), defaultMinAppVersion, rs.getObject(2, OffsetDateTime.class), rs.getString(3))
                        : new MobileSettings(null, defaultMinAppVersion, null, null),
                com.pointregister.sync.application.AppVersionPolicy.KEY);
    }
}
