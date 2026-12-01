package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.domain.*;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Maintenance plans (MAINTENANCE_PLAN_MANAGE): for one asset, or for every asset of a category (and those below it)
 * in a branch (and those below it); triggers by the calendar, a meter (a number field: km, hours, cycles) or
 * whichever comes first; fixed or floating; a lead time; a checklist; a default assignee or vendor; blackout dates.
 * A plan belongs to its branch and sector: members see those they reach (404 otherwise). The scheduler
 * ({@link MaintenanceScheduler}) turns them into work orders.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MaintenancePlanService {
    static final int MAX_TASKS = 100;
    private static final TypeReference<List<MaintenanceRules.Blackout>> BLACKOUT = new TypeReference<>() {
    };

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final CategoryService categories;
    private final com.pointregister.movement.application.ThirdPartyService thirdParties;

    public MaintenancePlanService(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger, CategoryService categories,
                                  com.pointregister.movement.application.ThirdPartyService thirdParties) {
        this.thirdParties = thirdParties;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.categories = categories;
    }

    public record TaskIn(String text, MaintenancePlanTask.Kind kind, String unit, Boolean failRaisesCorrective) {
    }

    public record ExpectedPart(UUID partId, BigDecimal quantity) {
    }

    /** A plan: {@code assetId} or {@code categoryId} (with {@code branchId}, the branch its assets are in or below). */
    public record PlanIn(String name, MaintenancePlan.PlanType planType, UUID assetId, UUID categoryId, UUID branchId,
                         Integer calendarInterval, MaintenancePlan.CalendarUnit calendarUnit, String meterFieldKey, BigDecimal meterInterval,
                         MaintenancePlan.Rule rule, MaintenancePlan.Basis basis, LocalDate anchorDate, Integer leadDays, BigDecimal leadMeter,
                         WorkOrder.Priority priority, UUID defaultAssigneeMembershipId, UUID defaultVendorId,
                         List<ExpectedPart> expectedParts, List<MaintenanceRules.Blackout> blackout, String description, List<TaskIn> tasks) {
    }

    /**
     * Only the values sent change ({@code tasks} replaces the checklist; {@code clearCalendar}/{@code clearMeter} drop a
     * trigger); what the plan covers does not change. {@code version} is the one read.
     */
    public record PlanChange(Long version, String name, Integer calendarInterval, MaintenancePlan.CalendarUnit calendarUnit,
                             Boolean clearCalendar, String meterFieldKey, BigDecimal meterInterval, Boolean clearMeter,
                             MaintenancePlan.Rule rule, MaintenancePlan.Basis basis, LocalDate anchorDate, Boolean clearAnchorDate,
                             Integer leadDays, BigDecimal leadMeter, WorkOrder.Priority priority, UUID defaultAssigneeMembershipId,
                             UUID defaultVendorId, Boolean clearDefaultAssignee, Boolean clearDefaultVendor,
                             List<ExpectedPart> expectedParts, List<MaintenanceRules.Blackout> blackout, String description,
                             List<TaskIn> tasks) {
    }

    public record TaskView(UUID id, int seq, String text, MaintenancePlanTask.Kind kind, String unit, boolean failRaisesCorrective) {
    }

    public record PlanView(UUID id, String name, MaintenancePlan.PlanType planType, String sectorCode, UUID assetId, UUID categoryId,
                           UUID branchId, Integer calendarInterval, MaintenancePlan.CalendarUnit calendarUnit, String meterFieldKey,
                           BigDecimal meterInterval, MaintenancePlan.Rule rule, MaintenancePlan.Basis basis, LocalDate anchorDate,
                           int leadDays, BigDecimal leadMeter, WorkOrder.Priority priority, UUID defaultAssigneeMembershipId,
                           UUID defaultVendorId, JsonNode expectedParts, JsonNode blackout, String description, boolean active,
                           List<TaskView> tasks, OffsetDateTime createdAt, long version) {
    }

    /** One asset's next due point under a plan; {@code kind}: CALENDAR, METER (the projected date) or both. */
    public record Due(UUID assetId, String assetCode, String assetName, LocalDate dueDate, BigDecimal dueMeter, String kind) {
    }

    // ---- reading

    /** {@code GET /maintenance-plans}: in reach, by name ({@code ?branchId=&sector=&assetId=&active=}). */
    public PagedResult<PlanView> list(Pageable pageable, UUID branchId, String sector, UUID assetId, Boolean active) {
        StringBuilder sql = new StringBuilder("SELECT p.id FROM maintenance_plan p WHERE p.deleted_at IS NULL");
        Map<String, Object> params = new HashMap<>();
        BranchScope scope = access.scope();
        if (!scope.all()) {
            List<UUID> reach = branches.reachableIds(scope);
            sql.append(" AND p.branch_id IN (:reach)");
            params.put("reach", reach.isEmpty() ? List.of(new UUID(0, 0)) : reach);
        }
        SectorScope sectors = access.sectorScope();
        String code = sector == null || sector.isBlank() ? null : sector.strip().toUpperCase(Locale.ROOT);
        if (code != null) {
            access.requireSector(code);
            sql.append(" AND p.sector_code = :sector");
            params.put("sector", code);
        } else if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            sql.append(" AND p.sector_code IN (:sectors)");
            params.put("sectors", codes.isEmpty() ? List.of("") : codes);
        }
        if (branchId != null) {
            sql.append(" AND p.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ CAST(:path AS ltree))");
            params.put("org", CurrentUser.organisationId());
            params.put("path", branches.getReachable(branchId).getPath());
        }
        if (assetId != null) {
            sql.append(" AND p.asset_id = :asset");
            params.put("asset", assetId);
        }
        if (active != null) {
            sql.append(" AND p.active = :active");
            params.put("active", active);
        }
        sql.append(" ORDER BY lower(p.name), p.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(params), pageable, r -> (UUID) r.get(0));
        Map<UUID, MaintenancePlan> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) {
            MaintenancePlan.query(cs.getEm()).whereIn(MaintenancePlan._id, ids.pageResult()).list().forEach(p -> byId.put(p.getId(), p));
        }
        return Pagination.withContent(ids, ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).map(this::view).toList());
    }

    /** {@code GET /maintenance-plans/{id}}. 404 {@code PLAN_NOT_FOUND}. */
    public PlanView get(UUID id) {
        return view(visible(id));
    }

    /**
     * {@code GET /maintenance-plans/{id}/schedule?from=&to=}: the due dates in the period, per asset (a calendar plan
     * repeats; a meter due date is projected from the last 30 days' use, once). At most 366 days.
     */
    public List<Due> schedule(UUID id, LocalDate from, LocalDate to) {
        MaintenancePlan p = visible(id);
        LocalDate start = from == null ? AppTime.today() : from;
        LocalDate end = to == null ? start.plusDays(90) : to;
        if (end.isBefore(start) || end.isAfter(start.plusDays(366))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a period of up to a year.", "PERIOD_INVALID");
        }
        List<Due> out = new ArrayList<>();
        for (UUID assetId : assetsOf(p)) {
            AssetLedger.AssetRef a = ledger.find(assetId);
            PlanAssetState s = state(p.getId(), assetId);
            if (p.getCalendarInterval() != null && p.getRule() != MaintenancePlan.Rule.METER) {
                LocalDate due = s != null && s.getNextDueDate() != null ? s.getNextDueDate()
                        : MaintenanceRules.nextCalendarDue(p.getBasis(), p.getAnchorDate(), AppTime.today(), s == null ? null : s.getLastDoneAt(),
                        p.getCalendarInterval(), p.getCalendarUnit());
                for (int k = 0; !due.isAfter(end) && k < 20_000; k++) {
                    if (!due.isBefore(start)) out.add(new Due(assetId, a.code(), a.name(), due, null, "CALENDAR"));
                    due = MaintenanceRules.add(due, p.getCalendarInterval(), p.getCalendarUnit());
                }
            }
            if (p.getMeterInterval() != null && p.getRule() != MaintenancePlan.Rule.CALENDAR && s != null && s.getNextDueMeter() != null) {
                LocalDate projected = s.getProjectedDueDate();
                if (projected == null || (!projected.isBefore(start) && !projected.isAfter(end))) {
                    out.add(new Due(assetId, a.code(), a.name(), projected, s.getNextDueMeter(), "METER"));
                }
            }
        }
        out.sort(Comparator.comparing(Due::dueDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Due::assetName,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    // ---- writing

    /**
     * {@code POST /maintenance-plans}. 400 {@code NAME_REQUIRED}, {@code TARGET_REQUIRED} (one asset or one category),
     * {@code BRANCH_REQUIRED}, {@code TRIGGER_REQUIRED}, {@code INTERVAL_INVALID}, {@code METER_FIELD_INVALID},
     * {@code RULE_INVALID}, {@code LEAD_INVALID}, {@code BLACKOUT_INVALID}, {@code TASKS_INVALID},
     * {@code ASSIGNEE_INVALID}; 404 {@code ASSET_NOT_FOUND}, {@code CATEGORY_NOT_FOUND}, {@code BRANCH_NOT_FOUND}.
     */
    @Transactional
    public PlanView create(PlanIn in) {
        String name = name(in.name());
        if ((in.assetId() == null) == (in.categoryId() == null)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose one asset or one category.", "TARGET_REQUIRED");
        }
        MaintenancePlan p = new MaintenancePlan();
        p.setId(JavaUtils.genId());
        p.setOrganisationId(CurrentUser.organisationId());
        p.setName(name);
        p.setPlanType(in.planType() == null ? MaintenancePlan.PlanType.PREVENTIVE : in.planType());
        if (in.assetId() != null) {
            AssetLedger.AssetRef a = ledger.reachable(in.assetId());
            p.setAssetId(a.id());
            p.setSectorCode(a.sectorCode());
            p.setBranchId(a.branchId());
        } else {
            var c = category(in.categoryId());
            if (in.branchId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch the plan covers.", "BRANCH_REQUIRED");
            p.setCategoryId(c.getId());
            p.setSectorCode(c.getSectorCode());
            p.setBranchId(reachableBranch(in.branchId()));
        }
        p.setCalendarInterval(in.calendarInterval());
        p.setCalendarUnit(in.calendarUnit());
        p.setMeterFieldKey(meterField(p.getSectorCode(), in.meterFieldKey()));
        p.setMeterInterval(in.meterInterval());
        p.setRule(in.rule() == null ? MaintenancePlan.Rule.FIRST : in.rule());
        p.setBasis(in.basis() == null ? MaintenancePlan.Basis.FLOATING : in.basis());
        p.setAnchorDate(in.anchorDate());
        p.setLeadDays(in.leadDays() == null ? 7 : in.leadDays());
        p.setLeadMeter(in.leadMeter() == null ? BigDecimal.ZERO : in.leadMeter());
        p.setPriority(in.priority() == null ? WorkOrder.Priority.NORMAL : in.priority());
        p.setDefaultAssigneeMembershipId(in.defaultAssigneeMembershipId());
        p.setDefaultVendorId(in.defaultVendorId());
        p.setExpectedParts(MaintenanceSettingsService.JSON.writeValueAsString(in.expectedParts() == null ? List.of() : in.expectedParts()));
        p.setBlackout(MaintenanceSettingsService.JSON.writeValueAsString(MaintenanceRules.blackout(in.blackout())));
        p.setDescription(MaintenanceRules.note(in.description(), 2000));
        validate(p);
        cs.save(p);
        cs.flush();
        replaceTasks(p, in.tasks());
        return view(p);
    }

    /** {@code PATCH /maintenance-plans/{id}}: as {@link #create}; 409 {@code VERSION_CONFLICT}. */
    @Transactional
    public PlanView update(UUID id, PlanChange in) {
        MaintenancePlan p = writable(id, in.version());
        if (in.name() != null) p.setName(name(in.name()));
        if (Boolean.TRUE.equals(in.clearCalendar())) {
            p.setCalendarInterval(null);
            p.setCalendarUnit(null);
        }
        if (in.calendarInterval() != null) p.setCalendarInterval(in.calendarInterval());
        if (in.calendarUnit() != null) p.setCalendarUnit(in.calendarUnit());
        if (Boolean.TRUE.equals(in.clearMeter())) {
            p.setMeterFieldKey(null);
            p.setMeterInterval(null);
        }
        if (in.meterFieldKey() != null) p.setMeterFieldKey(meterField(p.getSectorCode(), in.meterFieldKey()));
        if (in.meterInterval() != null) p.setMeterInterval(in.meterInterval());
        if (in.rule() != null) p.setRule(in.rule());
        if (in.basis() != null) p.setBasis(in.basis());
        if (in.anchorDate() != null) p.setAnchorDate(in.anchorDate());
        if (Boolean.TRUE.equals(in.clearAnchorDate())) p.setAnchorDate(null);
        if (in.leadDays() != null) p.setLeadDays(in.leadDays());
        if (in.leadMeter() != null) p.setLeadMeter(in.leadMeter());
        if (in.priority() != null) p.setPriority(in.priority());
        if (in.defaultAssigneeMembershipId() != null) p.setDefaultAssigneeMembershipId(in.defaultAssigneeMembershipId());
        if (in.defaultVendorId() != null) p.setDefaultVendorId(in.defaultVendorId());
        if (Boolean.TRUE.equals(in.clearDefaultAssignee())) p.setDefaultAssigneeMembershipId(null);
        if (Boolean.TRUE.equals(in.clearDefaultVendor())) p.setDefaultVendorId(null);
        if (in.expectedParts() != null) p.setExpectedParts(MaintenanceSettingsService.JSON.writeValueAsString(in.expectedParts()));
        if (in.blackout() != null) p.setBlackout(MaintenanceSettingsService.JSON.writeValueAsString(MaintenanceRules.blackout(in.blackout())));
        if (in.description() != null) p.setDescription(MaintenanceRules.note(in.description(), 2000));
        validate(p);
        cs.save(p);
        cs.flush();
        if (in.tasks() != null) replaceTasks(p, in.tasks());
        // the triggers may have changed: the next check works the due points out again
        for (PlanAssetState s : PlanAssetState.query(cs.getEm()).where(PlanAssetState._planId, p.getId()).list()) {
            s.setNextDueDate(null);
            s.setNextDueMeter(null);
            s.setProjectedDueDate(null);
            cs.save(s);
        }
        cs.flush();
        return view(p);
    }

    /** {@code POST /maintenance-plans/{id}/pause} and {@code /resume}: a paused plan creates no work. */
    @Transactional
    public PlanView setActive(UUID id, Long version, boolean active) {
        MaintenancePlan p = writable(id, version);
        p.setActive(active);
        cs.save(p);
        cs.flush();
        return view(p);
    }

    // ---- for the scheduler and the work orders

    /** The assets a plan covers now: its asset, or the category's (and those below) in its branch (and below), on the register. */
    List<UUID> assetsOf(MaintenancePlan p) {
        String gone = "('DISPOSED', 'TRANSFERRED_OUT')";
        if (p.getAssetId() != null) {
            return cs.sql("SELECT a.id FROM asset a WHERE a.id = :id AND a.deleted_at IS NULL AND a.status NOT IN " + gone)
                    .param("id", p.getAssetId()).list(r -> (UUID) r.get(0));
        }
        return cs.sql("""
                        SELECT a.id FROM asset a
                        JOIN asset_category c ON c.id = a.category_id
                        JOIN branch b ON b.id = a.branch_id
                        WHERE a.organisation_id = :org AND a.deleted_at IS NULL AND a.status NOT IN %s
                          AND c.path <@ (SELECT pc.path FROM asset_category pc WHERE pc.id = :category)
                          AND b.path <@ (SELECT pb.path FROM branch pb WHERE pb.id = :branch)
                        ORDER BY a.id""".formatted(gone))
                .param("org", p.getOrganisationId()).param("category", p.getCategoryId()).param("branch", p.getBranchId())
                .list(r -> (UUID) r.get(0));
    }

    List<MaintenancePlanTask> tasksOf(UUID planId) {
        return MaintenancePlanTask.query(cs.getEm()).where(MaintenancePlanTask._planId, planId).andWhereIsNull(MaintenancePlanTask._deletedAt)
                .orderByAsc(MaintenancePlanTask._seq).list();
    }

    static List<MaintenanceRules.Blackout> blackoutOf(MaintenancePlan p) {
        List<MaintenanceRules.Blackout> b = MaintenanceSettingsService.JSON.readValue(p.getBlackout(), BLACKOUT);
        return b == null ? List.of() : b;
    }

    PlanAssetState state(UUID planId, UUID assetId) {
        return PlanAssetState.query(cs.getEm()).where(PlanAssetState._planId, planId).andWhere(PlanAssetState._assetId, assetId).execute();
    }

    // ---- helpers

    private void validate(MaintenancePlan p) {
        if (p.getCalendarInterval() == null && p.getMeterInterval() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Set a calendar interval, a meter interval, or both.", "TRIGGER_REQUIRED");
        }
        if ((p.getCalendarInterval() == null) != (p.getCalendarUnit() == null)
                || (p.getCalendarInterval() != null && (p.getCalendarInterval() < 1 || p.getCalendarInterval() > 1000))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A calendar interval is 1 to 1000 days, weeks, months or years.", "INTERVAL_INVALID");
        }
        if ((p.getMeterFieldKey() == null) != (p.getMeterInterval() == null)
                || (p.getMeterInterval() != null && p.getMeterInterval().signum() <= 0)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A meter interval needs the meter field and a value above 0.", "INTERVAL_INVALID");
        }
        if ((p.getRule() == MaintenancePlan.Rule.CALENDAR && p.getCalendarInterval() == null)
                || (p.getRule() == MaintenancePlan.Rule.METER && p.getMeterInterval() == null)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The rule needs its trigger.", "RULE_INVALID");
        }
        if (p.getLeadDays() < 0 || p.getLeadDays() > 365 || p.getLeadMeter().signum() < 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The lead time is 0 to 365 days (and 0 or more on the meter).", "LEAD_INVALID");
        }
        // the vendor is copied into each work order (a foreign key): it must be the organisation's, and open
        if (p.getDefaultVendorId() != null && !thirdParties.get(p.getDefaultVendorId()).active()) {
            throw new ApiError(HttpStatus.CONFLICT, "This vendor is closed.", "THIRD_PARTY_CLOSED");
        }
        if (p.getDefaultAssigneeMembershipId() != null) {
            boolean ok = access.recipients(p.getOrganisationId(), "WORK_ORDER_EXECUTE", List.of(p.getBranchId()), List.of(p.getSectorCode()),
                    List.of()).stream().anyMatch(r -> r.membershipId().equals(p.getDefaultAssigneeMembershipId()));
            if (!ok) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Choose an active member who carries out work orders at this branch.",
                        "ASSIGNEE_INVALID");
            }
        }
    }

    private void replaceTasks(MaintenancePlan p, List<TaskIn> tasks) {
        List<TaskIn> list = tasks == null ? List.of() : tasks;
        if (list.size() > MAX_TASKS) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + MAX_TASKS + " tasks.", "TASKS_INVALID");
        for (TaskIn t : list) {
            if (t == null || t.text() == null || t.text().isBlank() || t.text().trim().length() > 300) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Each task has a text of up to 300 characters.", "TASKS_INVALID");
            }
        }
        for (MaintenancePlanTask old : tasksOf(p.getId())) cs.delete(old);
        cs.flush();
        int seq = 1;
        for (TaskIn t : list) {
            MaintenancePlanTask x = new MaintenancePlanTask();
            x.setId(JavaUtils.genId());
            x.setOrganisationId(p.getOrganisationId());
            x.setPlanId(p.getId());
            x.setSeq(seq++);
            x.setText(t.text().trim());
            x.setKind(t.kind() == null ? MaintenancePlanTask.Kind.CHECK : t.kind());
            x.setUnit(JavaUtils.trimToNull(t.unit()));
            x.setFailRaisesCorrective(Boolean.TRUE.equals(t.failRaisesCorrective()));
            cs.save(x);
        }
        cs.flush();
    }

    /** A number field (INTEGER or DECIMAL) of the sector; null stays null. 400 {@code METER_FIELD_INVALID}. */
    private String meterField(String sector, String key) {
        if (key == null || key.isBlank()) return null;
        String k = key.trim();
        boolean ok = categories.fields(sector, null).stream()
                .anyMatch(f -> f.key().equals(k) && (f.type() == FieldType.INTEGER || f.type() == FieldType.DECIMAL));
        if (!ok) throw new ApiError(HttpStatus.BAD_REQUEST, "The meter is a number field of the sector (km, hours, cycles).", "METER_FIELD_INVALID");
        return k;
    }

    /** A category of the organisation in the caller's sectors; 404 {@code CATEGORY_NOT_FOUND}. */
    private com.pointregister.catalogue.domain.AssetCategory category(UUID id) {
        var c = id == null ? null : com.pointregister.catalogue.domain.AssetCategory.query(cs.getEm())
                .where(com.pointregister.catalogue.domain.AssetCategory._id, id)
                .andWhereIsNull(com.pointregister.catalogue.domain.AssetCategory._deletedAt).execute();
        if (c == null || !access.sectorScope().reaches(c.getSectorCode())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
        }
        return c;
    }

    private UUID reachableBranch(UUID id) {
        try {
            return branches.getReachable(id).getId();
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
        }
    }

    private MaintenancePlan visible(UUID id) {
        MaintenancePlan p = id == null ? null
                : MaintenancePlan.query(cs.getEm()).where(MaintenancePlan._id, id).andWhereIsNull(MaintenancePlan._deletedAt).execute();
        if (p == null || !access.sectorScope().reaches(p.getSectorCode())) throw notFound();
        try {
            branches.getReachable(p.getBranchId());
        } catch (ApiError e) {
            throw notFound();
        }
        return p;
    }

    private MaintenancePlan writable(UUID id, Long version) {
        MaintenancePlan p = visible(id);
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(p, LockModeType.PESSIMISTIC_WRITE);
        if (version != p.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This plan was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        return p;
    }

    private static String name(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the plan.", "NAME_REQUIRED");
        if (n.length() > 120) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 120 characters.", "NAME_REQUIRED");
        return n;
    }

    private PlanView view(MaintenancePlan p) {
        List<TaskView> tasks = tasksOf(p.getId()).stream()
                .map(t -> new TaskView(t.getId(), t.getSeq(), t.getText(), t.getKind(), t.getUnit(), t.isFailRaisesCorrective())).toList();
        return new PlanView(p.getId(), p.getName(), p.getPlanType(), p.getSectorCode(), p.getAssetId(), p.getCategoryId(), p.getBranchId(),
                p.getCalendarInterval(), p.getCalendarUnit(), p.getMeterFieldKey(), p.getMeterInterval(), p.getRule(), p.getBasis(),
                p.getAnchorDate(), p.getLeadDays(), p.getLeadMeter(), p.getPriority(), p.getDefaultAssigneeMembershipId(),
                p.getDefaultVendorId(), MaintenanceSettingsService.JSON.readTree(p.getExpectedParts()),
                MaintenanceSettingsService.JSON.readTree(p.getBlackout()), p.getDescription(), p.isActive(), tasks, p.getCreatedAt(),
                p.getVersion());
    }

    static ApiError notFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "Maintenance plan not found", "PLAN_NOT_FOUND");
    }
}
