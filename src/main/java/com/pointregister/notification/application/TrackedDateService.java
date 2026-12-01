package com.pointregister.notification.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.notification.domain.ReminderRule;
import com.pointregister.notification.domain.TrackedDate;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Tracked dates and their reminders.
 * <ul>
 *   <li>Where they come from (refreshed each night, and whenever asked): each asset's date fields marked tracked
 *       (insurance, roadworthy, warranty, licence, calibration), service contracts' end dates, and preventive due dates
 *       when the organisation has a reminder rule for them. A changed date re-arms its reminders (the key carries the
 *       date); an asset that leaves, or a field cleared, closes it.</li>
 *   <li>Reminder rules per kind (an organisation default, overridden for a category and those below it): the days
 *       before (60, 30, 7, 0 by default), then every N days while overdue; who is told (the custodian, the branch's
 *       managers, holders of a role there, named members); escalation after N days overdue; the custodian's channels
 *       (texts by default).</li>
 *   <li>The nightly job ({@link ReminderJob}, 06:00) publishes each reminder once: its key is the type, the tracked
 *       date, the step and the date.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TrackedDateService {
    static final JsonMapper JSON = JsonMapper.builder().build();
    /** The rule when the organisation set none for a kind. */
    static final Rule DEFAULT = new Rule(List.of(60, 30, 7, 0), 7, new Who(true, true, List.of(), List.of()),
            List.of(new Escalation(7, new Who(false, true, List.of(), List.of())), new Escalation(14, new Who(false, false, List.of("ADMIN"), List.of()))),
            List.of("IN_APP", "EMAIL", "SMS"));

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final NotificationService notifications;

    public TrackedDateService(CrudService cs, AccessService access, BranchService branches, NotificationService notifications) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.notifications = notifications;
    }

    // ---- rules

    /** Who is told: the custodian, the branch's managers (REMINDER_MANAGE there), holders of these roles there, named members. */
    public record Who(boolean custodian, boolean branchManagers, List<String> roles, List<UUID> members) {
    }

    public record Escalation(int afterDays, Who add) {
    }

    public record Rule(List<Integer> offsets, int overdueEveryDays, Who recipients, List<Escalation> escalation, List<String> custodianChannels) {
    }

    public record RuleView(UUID id, String kind, UUID categoryId, Rule rule, boolean active, long version) {
    }

    public record RuleIn(Long version, String kind, UUID categoryId, List<Integer> offsets, Integer overdueEveryDays, Who recipients,
                         List<Escalation> escalation, List<String> custodianChannels, Boolean active) {
    }

    /** {@code GET /organisation/reminder-rules}. */
    public List<RuleView> rules() {
        return ReminderRule.query(cs.getEm()).whereIsNull(ReminderRule._deletedAt).orderByAsc(ReminderRule._kind).list().stream().map(this::view).toList();
    }

    /**
     * {@code POST /organisation/reminder-rules} (or PATCH with an id): a kind's rule ('*' for every kind), optionally
     * for a category. 400 {@code KIND_REQUIRED}, {@code OFFSETS_INVALID}, {@code CHANNELS_INVALID}; 409
     * {@code RULE_EXISTS}, {@code VERSION_CONFLICT}.
     */
    @Transactional
    public RuleView saveRule(UUID id, RuleIn in) {
        ReminderRule r;
        if (id == null) {
            String kind = in.kind() == null ? "" : in.kind().strip().toLowerCase(Locale.ROOT);
            if (!kind.matches("^[a-z*][a-z0-9_]{0,59}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the kind of date.", "KIND_REQUIRED");
            long taken = cs.sql("SELECT count(*) FROM reminder_rule WHERE kind = :k AND category_id IS NOT DISTINCT FROM CAST(:c AS uuid) AND deleted_at IS NULL")
                    .param("k", kind).param("c", in.categoryId() == null ? null : in.categoryId().toString()).scalar(Long.class);
            if (taken > 0) throw new ApiError(HttpStatus.CONFLICT, "This kind already has a rule here: change it.", "RULE_EXISTS");
            r = new ReminderRule();
            r.setId(JavaUtils.genId());
            r.setOrganisationId(CurrentUser.organisationId());
            r.setKind(kind);
            r.setCategoryId(in.categoryId());
            r.setActive(true);
            apply(r, DEFAULT);
        } else {
            r = ReminderRule.query(cs.getEm()).where(ReminderRule._id, id).andWhereIsNull(ReminderRule._deletedAt).execute();
            if (r == null) throw new ApiError(HttpStatus.NOT_FOUND, "Reminder rule not found", "RULE_NOT_FOUND");
            if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
            cs.getEm().refresh(r, LockModeType.PESSIMISTIC_WRITE);
            if (in.version() != r.getVersion()) throw new ApiError(HttpStatus.CONFLICT, "Changed by someone else. Reload it.", "VERSION_CONFLICT");
        }
        Rule now = rule(r);
        Rule next = new Rule(in.offsets() != null ? offsets(in.offsets()) : now.offsets(),
                in.overdueEveryDays() != null ? every(in.overdueEveryDays()) : now.overdueEveryDays(),
                in.recipients() != null ? in.recipients() : now.recipients(),
                in.escalation() != null ? in.escalation() : now.escalation(),
                in.custodianChannels() != null ? NotificationRules.checkChoice(in.custodianChannels(), List.of(), false) : now.custodianChannels());
        apply(r, next);
        if (in.active() != null) r.setActive(in.active());
        cs.save(r);
        cs.flush();
        return view(r);
    }

    static List<Integer> offsets(List<Integer> in) {
        List<Integer> out = in.stream().filter(Objects::nonNull).distinct().sorted(Comparator.reverseOrder()).toList();
        if (out.size() > 10 || out.stream().anyMatch(o -> o < 0 || o > 365)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Up to 10 offsets, each 0 to 365 days.", "OFFSETS_INVALID");
        }
        return out;
    }

    private static int every(int days) {
        if (days < 0 || days > 365) throw new ApiError(HttpStatus.BAD_REQUEST, "Every 0 (never) to 365 days.", "OFFSETS_INVALID");
        return days;
    }

    private static void apply(ReminderRule r, Rule rule) {
        r.setOffsets(rule.offsets().toArray(Integer[]::new));
        r.setOverdueEveryDays(rule.overdueEveryDays());
        r.setRecipients(JSON.writeValueAsString(rule.recipients()));
        r.setEscalation(JSON.writeValueAsString(rule.escalation()));
        r.setCustodianChannels(rule.custodianChannels().toArray(String[]::new));
    }

    static Rule rule(ReminderRule r) {
        Who who = r.getRecipients() == null ? DEFAULT.recipients() : JSON.readValue(r.getRecipients(), Who.class);
        List<Escalation> esc = new ArrayList<>();
        if (r.getEscalation() != null) for (JsonNode n : JSON.readTree(r.getEscalation())) esc.add(JSON.treeToValue(n, Escalation.class));
        return new Rule(r.getOffsets() == null ? DEFAULT.offsets() : List.of(r.getOffsets()), r.getOverdueEveryDays(), nz(who), esc,
                r.getCustodianChannels() == null ? DEFAULT.custodianChannels() : List.of(r.getCustodianChannels()));
    }

    private static Who nz(Who w) {
        return new Who(w.custodian(), w.branchManagers(), w.roles() == null ? List.of() : w.roles(), w.members() == null ? List.of() : w.members());
    }

    private RuleView view(ReminderRule r) {
        return new RuleView(r.getId(), r.getKind(), r.getCategoryId(), rule(r), r.isActive(), r.getVersion());
    }

    // ---- the sources

    /**
     * Refreshes the organisation's tracked dates from their sources (bound to it): asset date fields marked tracked,
     * contract end dates, and preventive due dates when a 'preventive' rule exists. Returns how many are active.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sync(UUID org) {
        Map<String, Object> p = Map.of("org", org);
        cs.sql("""
                        INSERT INTO tracked_date (id, organisation_id, source, entity_type, entity_id, kind, label, asset_id, category_id, branch_id,
                                                  sector_code, due_date, status, created_at, created_by)
                        SELECT gen_random_uuid(), a.organisation_id, 'ASSET_FIELD', 'asset', a.id, f.field_key,
                               left(f.label || ': ' || COALESCE(a.code || ' ', '') || a.name, 300), a.id, a.category_id, a.branch_id, a.sector_code,
                               CAST(a.attributes ->> f.field_key AS date), 'ACTIVE', now(), 'system'
                        FROM asset a JOIN field_definition f ON f.organisation_id = a.organisation_id AND f.sector_code = a.sector_code
                        WHERE a.organisation_id = :org AND a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                          AND f.tracked AND f.field_type = 'DATE' AND f.deleted_at IS NULL
                          AND (a.attributes ->> f.field_key) ~ '^\\d{4}-\\d{2}-\\d{2}$'
                        ON CONFLICT (organisation_id, source, entity_id, kind) DO UPDATE SET due_date = EXCLUDED.due_date, label = EXCLUDED.label,
                            branch_id = EXCLUDED.branch_id, category_id = EXCLUDED.category_id, status = 'ACTIVE', updated_at = now()
                        WHERE tracked_date.due_date IS DISTINCT FROM EXCLUDED.due_date OR tracked_date.status <> 'ACTIVE'
                           OR tracked_date.branch_id IS DISTINCT FROM EXCLUDED.branch_id""").params(p).update();
        // an asset gone, or its field cleared or no longer tracked: closed
        cs.sql("""
                        UPDATE tracked_date t SET status = 'CLOSED', updated_at = now()
                        WHERE t.organisation_id = :org AND t.source = 'ASSET_FIELD' AND t.status = 'ACTIVE' AND NOT EXISTS (
                          SELECT 1 FROM asset a JOIN field_definition f ON f.organisation_id = a.organisation_id AND f.sector_code = a.sector_code
                          WHERE a.id = t.entity_id AND f.field_key = t.kind AND f.tracked AND f.deleted_at IS NULL AND a.deleted_at IS NULL
                            AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND (a.attributes ->> f.field_key) ~ '^\\d{4}-\\d{2}-\\d{2}$')""")
                .params(p).update();
        cs.sql("""
                        INSERT INTO tracked_date (id, organisation_id, source, entity_type, entity_id, kind, label, due_date, status, created_at, created_by)
                        SELECT gen_random_uuid(), c.organisation_id, 'CONTRACT', 'service_contract', c.id, 'contract_end',
                               left('Contract ' || c.number || ' with ' || t.name, 300), c.end_date, 'ACTIVE', now(), 'system'
                        FROM service_contract c JOIN third_party t ON t.id = c.vendor_id
                        WHERE c.organisation_id = :org AND c.active AND c.deleted_at IS NULL
                        ON CONFLICT (organisation_id, source, entity_id, kind) DO UPDATE SET due_date = EXCLUDED.due_date, label = EXCLUDED.label,
                            status = 'ACTIVE', updated_at = now()
                        WHERE tracked_date.due_date IS DISTINCT FROM EXCLUDED.due_date OR tracked_date.status <> 'ACTIVE'""").params(p).update();
        cs.sql("""
                        UPDATE tracked_date t SET status = 'CLOSED', updated_at = now() WHERE t.organisation_id = :org AND t.source = 'CONTRACT'
                          AND t.status = 'ACTIVE' AND NOT EXISTS (SELECT 1 FROM service_contract c WHERE c.id = t.entity_id AND c.active AND c.deleted_at IS NULL)""")
                .params(p).update();
        boolean preventive = cs.sql("SELECT count(*) FROM reminder_rule WHERE organisation_id = :org AND kind = 'preventive' AND active AND deleted_at IS NULL")
                .params(p).scalar(Long.class) > 0;
        if (preventive) {
            cs.sql("""
                            INSERT INTO tracked_date (id, organisation_id, source, entity_type, entity_id, kind, label, asset_id, category_id, branch_id,
                                                      sector_code, due_date, status, created_at, created_by)
                            SELECT gen_random_uuid(), s.organisation_id, 'PREVENTIVE', 'plan_asset_state', s.id, 'preventive',
                                   left(pl.name || ': ' || COALESCE(a.code || ' ', '') || a.name, 300), a.id, a.category_id, a.branch_id, a.sector_code,
                                   COALESCE(s.next_due_date, s.projected_due_date), 'ACTIVE', now(), 'system'
                            FROM plan_asset_state s JOIN maintenance_plan pl ON pl.id = s.plan_id JOIN asset a ON a.id = s.asset_id
                            WHERE s.organisation_id = :org AND s.deleted_at IS NULL AND pl.active AND pl.deleted_at IS NULL
                              AND COALESCE(s.next_due_date, s.projected_due_date) IS NOT NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                            ON CONFLICT (organisation_id, source, entity_id, kind) DO UPDATE SET due_date = EXCLUDED.due_date, status = 'ACTIVE',
                                updated_at = now()
                            WHERE tracked_date.due_date IS DISTINCT FROM EXCLUDED.due_date OR tracked_date.status <> 'ACTIVE'""").params(p).update();
        }
        cs.sql("""
                        UPDATE tracked_date t SET status = 'CLOSED', updated_at = now() WHERE t.organisation_id = :org AND t.source = 'PREVENTIVE'
                          AND t.status = 'ACTIVE' AND (NOT :preventive OR NOT EXISTS (
                            SELECT 1 FROM plan_asset_state s JOIN maintenance_plan pl ON pl.id = s.plan_id
                            WHERE s.id = t.entity_id AND s.deleted_at IS NULL AND pl.active AND pl.deleted_at IS NULL))""")
                .param("org", org).param("preventive", preventive).update();
        Long active = cs.sql("SELECT count(*) FROM tracked_date WHERE organisation_id = :org AND status = 'ACTIVE' AND deleted_at IS NULL")
                .params(p).scalar(Long.class);
        return active == null ? 0 : active.intValue();
    }

    // ---- the reminders

    /** Publishes the reminders due {@code today} in the organisation (bound to it); returns how many notifications were made. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int remind(UUID org, LocalDate today) {
        List<ReminderRule> rules = ReminderRule.query(cs.getEm()).where(ReminderRule._organisationId, org).andWhere(ReminderRule._active, true)
                .andWhereIsNull(ReminderRule._deletedAt).list();
        int made = 0;
        for (TrackedDate t : TrackedDate.query(cs.getEm()).where(TrackedDate._organisationId, org).andWhere(TrackedDate._status, TrackedDate.Status.ACTIVE)
                .andWhereIsNull(TrackedDate._deletedAt).list()) {
            Rule rule = ruleFor(t, rules);
            String step = NotificationRules.reminderStep(t.getDueDate(), today, rule.offsets(), rule.overdueEveryDays());
            if (step == null) continue;
            long late = Math.max(0, ChronoUnit.DAYS.between(t.getDueDate(), today));
            boolean overdue = step.startsWith("overdue");
            String type = overdue ? "REMINDER_OVERDUE" : "REMINDER_DUE";
            Set<UUID> others = new LinkedHashSet<>();
            UUID custodian = null;
            List<Who> whos = new ArrayList<>(List.of(rule.recipients()));
            if (overdue) {
                for (Escalation e : rule.escalation()) if (late >= e.afterDays()) whos.add(e.add());
            }
            for (Who who : whos) {
                if (who.custodian() && custodian == null) custodian = custodianOf(t);
                others.addAll(people(org, t, who));
            }
            String title = title(t, today);
            String body = t.getLabel() + (overdue ? " was due on " + t.getDueDate() + " (" + late + " days ago)." : " is due on " + t.getDueDate() + ".")
                    + " Renew it, then record the new date.";
            String link = t.getAssetId() != null ? "/assets/" + t.getAssetId() : "CONTRACT".equals(t.getSource().name())
                    ? "/maintenance/contracts?id=" + t.getEntityId() : "/renewals";
            String key = NotificationRules.dedupeKey(type, t.getId(), step, t.getDueDate());
            if (custodian != null) {
                made += notifications.publish(NotificationService.Event.of(type, org, List.of(custodian), title, body)
                        .about(t.getEntityType(), t.getEntityId(), link).branch(t.getBranchId()).once(key)
                        .plus(new LinkedHashSet<>(rule.custodianChannels())));
                others.remove(custodian);
            }
            if (!others.isEmpty()) {
                made += notifications.publish(NotificationService.Event.of(type, org, others, title, body)
                        .about(t.getEntityType(), t.getEntityId(), link).branch(t.getBranchId()).once(key));
            }
        }
        return made;
    }

    static String title(TrackedDate t, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, t.getDueDate());
        String when = days > 1 ? "due in " + days + " days" : days == 1 ? "due tomorrow" : days == 0 ? "due today"
                : (-days) + (days == -1 ? " day overdue" : " days overdue");
        return t.getLabel() + ": " + when;
    }

    /** The rule of the tracked date: its category's (or the nearest one above), else the kind's, else '*', else the default. */
    Rule ruleFor(TrackedDate t, List<ReminderRule> rules) {
        List<UUID> lineage = t.getCategoryId() == null ? List.of() : cs.sql("""
                        SELECT c.id FROM asset_category c, asset_category me WHERE me.id = :cat AND me.path <@ c.path ORDER BY nlevel(c.path) DESC""")
                .param("cat", t.getCategoryId()).list(r -> (UUID) r.get(0));
        return pick(t.getKind(), lineage, rules.stream().map(r -> new Candidate(r.getKind(), r.getCategoryId(), rule(r))).toList());
    }

    record Candidate(String kind, UUID categoryId, Rule rule) {
    }

    /** Pure: the closest category's rule for the kind, else the kind's own, else '*' (by category, then plain), else the default. */
    static Rule pick(String kind, List<UUID> categoryLineage, List<Candidate> rules) {
        for (String k : List.of(kind, "*")) {
            for (UUID c : categoryLineage) {
                for (Candidate r : rules) if (r.kind().equals(k) && c.equals(r.categoryId())) return r.rule();
            }
            for (Candidate r : rules) if (r.kind().equals(k) && r.categoryId() == null) return r.rule();
        }
        return DEFAULT;
    }

    private UUID custodianOf(TrackedDate t) {
        if (t.getAssetId() == null) return null;
        return cs.sql("SELECT custodian_membership_id FROM asset WHERE id = :a").param("a", t.getAssetId()).scalar(UUID.class);
    }

    /**
     * The members a 'who' names who reach the tracked date: its branch (a contract's: the branches it names, none for the
     * whole organisation) and its sector. Roles and named people outside that reach hear nothing of it.
     */
    private Set<UUID> people(UUID org, TrackedDate t, Who who) {
        Set<UUID> out = new LinkedHashSet<>();
        List<UUID> where = branchesOf(t);
        List<String> sectors = t.getSectorCode() == null ? List.of() : List.of(t.getSectorCode());
        if (who.branchManagers()) access.recipients(org, "REMINDER_MANAGE", where, sectors, List.of()).forEach(r -> out.add(r.membershipId()));
        if (who.roles() != null && !who.roles().isEmpty()) out.addAll(access.inReach(org, who.roles(), null, where, sectors));
        if (who.members() != null && !who.members().isEmpty()) out.addAll(access.inReach(org, null, who.members(), where, sectors));
        return out;
    }

    /** The branches a tracked date is at: its own, or the branches its contract names (none: the whole organisation's). */
    private List<UUID> branchesOf(TrackedDate t) {
        if (t.getBranchId() != null) return List.of(t.getBranchId());
        if (t.getSource() != TrackedDate.Source.CONTRACT) return List.of();
        return cs.sql("""
                        SELECT CAST(b AS uuid) FROM service_contract c, jsonb_array_elements_text(COALESCE(c.scope -> 'branchIds', CAST('[]' AS jsonb))) AS b
                        WHERE c.id = :id""").param("id", t.getEntityId()).list(r -> (UUID) r.get(0));
    }

    // ---- the Renewals page

    public record TrackedView(UUID id, String source, String kind, String label, UUID assetId, UUID entityId, UUID branchId, String branchName,
                              LocalDate dueDate, long daysLeft, String status) {
    }

    /** {@code GET /tracked-dates?from=&to=&branchId=&kind=&sector=}: active dates in reach, soonest first (overdue included). */
    public List<TrackedView> list(LocalDate from, LocalDate to, UUID branchId, String kind, String sector) {
        LocalDate today = AppTime.now().atZoneSameInstant(NotificationRules.ZONE).toLocalDate();
        StringBuilder sql = new StringBuilder("SELECT t.id FROM tracked_date t WHERE t.status = 'ACTIVE' AND t.deleted_at IS NULL"
                + " AND t.due_date <= :to");
        Map<String, Object> p = new HashMap<>();
        p.put("to", to != null ? to : today.plusDays(90));
        if (from != null) {
            sql.append(" AND t.due_date >= :from");
            p.put("from", from);
        }
        BranchScope scope = access.scope();
        if (!scope.all()) {
            List<UUID> reach = branches.reachableIds(scope);
            // a contract's date (no branch of its own) shows where the contract applies: one naming no branch everywhere
            sql.append(" AND (t.branch_id IN (:reach) OR t.branch_id IS NULL AND (t.source <> 'CONTRACT' OR EXISTS (SELECT 1 FROM service_contract c"
                    + " WHERE c.id = t.entity_id AND (jsonb_array_length(COALESCE(c.scope -> 'branchIds', CAST('[]' AS jsonb))) = 0"
                    + " OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(c.scope -> 'branchIds') AS sb(v) WHERE CAST(sb.v AS uuid) IN (:reach))))))");
            p.put("reach", reach.isEmpty() ? List.of(new UUID(0, 0)) : reach);
        }
        if (branchId != null) {
            sql.append(" AND t.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ CAST(:path AS ltree))");
            p.put("org", CurrentUser.organisationId());
            p.put("path", branches.getReachable(branchId).getPath());
        }
        SectorScope sectors = access.sectorScope();
        String s = sector == null || sector.isBlank() ? null : sector.strip().toUpperCase(Locale.ROOT);
        if (s != null) {
            access.requireSector(s);
            sql.append(" AND t.sector_code = :sector");
            p.put("sector", s);
        } else if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            sql.append(" AND (t.sector_code IS NULL OR t.sector_code IN (:sectors))");
            p.put("sectors", codes.isEmpty() ? List.of("") : codes);
        }
        if (kind != null && !kind.isBlank()) {
            sql.append(" AND t.kind = :kind");
            p.put("kind", kind.strip().toLowerCase(Locale.ROOT));
        }
        sql.append(" ORDER BY t.due_date, t.label LIMIT 2000");
        List<UUID> ids = cs.sql(sql.toString()).params(p).list(r -> (UUID) r.get(0));
        if (ids.isEmpty()) return List.of();
        Map<UUID, String> names = new HashMap<>();
        cs.sql("SELECT id, name FROM branch WHERE organisation_id = :org").param("org", CurrentUser.organisationId())
                .list(r -> names.put((UUID) r.get(0), r.getString(1)));
        Map<UUID, TrackedDate> byId = new HashMap<>();
        TrackedDate.query(cs.getEm()).whereIn(TrackedDate._id, ids).list().forEach(t -> byId.put(t.getId(), t));
        return ids.stream().map(byId::get).filter(Objects::nonNull).map(t -> new TrackedView(t.getId(), t.getSource().name(), t.getKind(),
                t.getLabel(), t.getAssetId(), t.getEntityId(), t.getBranchId(), names.get(t.getBranchId()), t.getDueDate(),
                ChronoUnit.DAYS.between(today, t.getDueDate()), t.getStatus().name())).toList();
    }

    /** One tracked date as the Renewals page shows it (after a renewal, whatever its new due date). */
    TrackedView view(TrackedDate t) {
        LocalDate today = AppTime.now().atZoneSameInstant(NotificationRules.ZONE).toLocalDate();
        String branchName = t.getBranchId() == null ? null
                : cs.sql("SELECT name FROM branch WHERE id = :id").param("id", t.getBranchId()).scalar(String.class);
        return new TrackedView(t.getId(), t.getSource().name(), t.getKind(), t.getLabel(), t.getAssetId(), t.getEntityId(), t.getBranchId(),
                branchName, t.getDueDate(), ChronoUnit.DAYS.between(today, t.getDueDate()), t.getStatus().name());
    }

    /** A tracked date the caller reaches (404 {@code TRACKED_DATE_NOT_FOUND}). */
    TrackedDate tracked(UUID id) {
        TrackedDate t = id == null ? null : TrackedDate.query(cs.getEm()).where(TrackedDate._id, id).andWhereIsNull(TrackedDate._deletedAt).execute();
        if (t == null) throw new ApiError(HttpStatus.NOT_FOUND, "Tracked date not found", "TRACKED_DATE_NOT_FOUND");
        if (t.getBranchId() != null) {
            try {
                branches.getReachable(t.getBranchId());
            } catch (ApiError e) {
                throw new ApiError(HttpStatus.NOT_FOUND, "Tracked date not found", "TRACKED_DATE_NOT_FOUND");
            }
        }
        if (t.getSectorCode() != null && !access.sectorScope().reaches(t.getSectorCode())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Tracked date not found", "TRACKED_DATE_NOT_FOUND");
        }
        return t;
    }

    /** After a renewal recorded at its source: the tracked date follows (and its reminders re-arm with the new date). */
    @Transactional(propagation = Propagation.MANDATORY)
    void renewed(TrackedDate t, LocalDate newDate) {
        t.setDueDate(newDate);
        t.setStatus(TrackedDate.Status.ACTIVE);
        cs.save(t);
        cs.flush();
    }
}
