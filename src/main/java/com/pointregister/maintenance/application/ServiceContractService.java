package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.ServiceContract;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Vendors' service contracts (the vendor is a Phase 3 third party): the number, what it covers (assets, categories and
 * the branches it applies in), its dates, value and payment terms, the visits included each year, the response and
 * completion targets by priority, whether parts are included, and its documents.
 * <p>
 * Work orders ask it through {@link ContractCover}: the contract covering an asset today (for a vendor) suggests the
 * vendor and gives its targets, which come before the organisation's. Each work order then records whether its targets
 * were met; the contract's performance is counted from them. Expiry is announced 60, 30 and 7 days before
 * ({@link MaintenanceAlertJob}).
 * <p>
 * A contract applying in some branches is seen by those who reach one of them; one naming no branch by everyone with
 * MAINTENANCE_VIEW. Changing contracts needs VENDOR_CONTRACT_MANAGE (the controller).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ServiceContractService implements ContractCover {
    static final String MEDIA_TARGET = "service_contract";
    private static final TypeReference<Map<String, List<UUID>>> SCOPE = new TypeReference<>() {
    };

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final AssetLedger ledger;
    private final ThirdPartyService thirdParties;
    private final com.pointregister.media.application.MediaService media;

    public ServiceContractService(CrudService cs, AccessService access, BranchService branches, AssetLedger ledger,
                                  ThirdPartyService thirdParties, com.pointregister.media.application.MediaService media) {
        this.media = media;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.ledger = ledger;
        this.thirdParties = thirdParties;
    }

    // ---- requests and views

    public record ScopeIn(List<UUID> assetIds, List<UUID> categoryIds, List<UUID> branchIds) {
    }

    /** Only the values sent change on an update; a new contract needs vendor, number, scope and dates. */
    public record ContractIn(Long version, UUID vendorId, String number, ScopeIn scope, LocalDate startDate, LocalDate endDate,
                             BigDecimal value, String currency, String paymentTerms, Integer visitsPerYear,
                             Map<WorkOrder.Priority, MaintenanceRules.Target> targets, Boolean partsIncluded, String notes, Boolean active) {
    }

    /** How the contract's work did: its work orders, and the targets met or missed (closed and completed ones). */
    public record Performance(long workOrders, long open, long responseMet, long responseMissed, long resolutionMet,
                              long resolutionMissed, BigDecimal cost, Integer visitsThisYear) {
    }

    public record ContractView(UUID id, UUID vendorId, String vendorName, String number, ScopeIn scope, LocalDate startDate,
                               LocalDate endDate, long daysLeft, boolean running, BigDecimal value, String currency, String paymentTerms,
                               Integer visitsPerYear, Map<WorkOrder.Priority, MaintenanceRules.Target> targets, boolean partsIncluded,
                               String notes, boolean active, Performance performance, long version) {
    }

    // ---- reading

    /** {@code GET /service-contracts}: by end date; {@code expiringWithin} days; a vendor; an asset (those covering it today). */
    public List<ContractView> list(UUID vendorId, Boolean active, Integer expiringWithin, UUID assetId) {
        LocalDate today = AppTime.today();
        List<ServiceContract> all = ServiceContract.query(cs.getEm()).whereIsNull(ServiceContract._deletedAt)
                .orderByAsc(ServiceContract._endDate).list();
        Set<UUID> covering = null;
        if (assetId != null) {
            AssetLedger.AssetRef a = ledger.reachable(assetId);
            covering = new HashSet<>();
            for (Ranked r : covering(a, null, today)) covering.add(r.contract().getId());
        }
        Set<UUID> finalCovering = covering;
        return views(all.stream()
                .filter(this::visible)
                .filter(c -> vendorId == null || vendorId.equals(c.getVendorId()))
                .filter(c -> active == null || c.isActive() == active)
                .filter(c -> expiringWithin == null || (!c.getEndDate().isBefore(today)
                        && !c.getEndDate().isAfter(today.plusDays(Math.max(0, Math.min(expiringWithin, 3650))))))
                .filter(c -> finalCovering == null || finalCovering.contains(c.getId()))
                .toList());
    }

    /** {@code GET /service-contracts/{id}}. 404 {@code CONTRACT_NOT_FOUND}. */
    public ContractView get(UUID id) {
        return views(List.of(contract(id))).getFirst();
    }

    // ---- writing

    /**
     * {@code POST /service-contracts}. 400 {@code VENDOR_REQUIRED}, {@code NUMBER_REQUIRED}, {@code SCOPE_REQUIRED},
     * {@code DATES_INVALID}, {@code TARGETS_INVALID}, {@code AMOUNT_INVALID}; 404 the vendor, an asset, category or
     * branch named; 409 {@code THIRD_PARTY_CLOSED}, {@code NUMBER_TAKEN}.
     */
    @Transactional
    public ContractView create(ContractIn in) {
        if (in.vendorId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the vendor.", "VENDOR_REQUIRED");
        ServiceContract c = new ServiceContract();
        c.setId(JavaUtils.genId());
        c.setOrganisationId(CurrentUser.organisationId());
        c.setVendorId(vendor(in.vendorId()));
        c.setNumber(number(in.number(), c.getVendorId(), null));
        ContractRules.Scope scope = scope(in.scope());
        ContractRules.requireCover(scope);
        requireWithinReach(scope);
        c.setScope(write(scope));
        ContractRules.requireDates(in.startDate(), in.endDate());
        c.setStartDate(in.startDate());
        c.setEndDate(in.endDate());
        apply(c, in);
        c.setActive(true);
        cs.save(c);
        cs.flush();
        return get(c.getId());
    }

    /** {@code PATCH /service-contracts/{id}}: a new end date (a renewal) announces its expiry afresh. */
    @Transactional
    public ContractView update(UUID id, ContractIn in) {
        ServiceContract c = contract(id);
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(c, LockModeType.PESSIMISTIC_WRITE);
        if (in.version() != c.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This contract was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        if (in.vendorId() != null && !in.vendorId().equals(c.getVendorId())) {
            c.setVendorId(vendor(in.vendorId()));
            // the number must be free under the new vendor too
            if (in.number() == null) number(c.getNumber(), c.getVendorId(), c.getId());
        }
        if (in.number() != null) c.setNumber(number(in.number(), c.getVendorId(), c.getId()));
        if (in.scope() != null) {
            ContractRules.Scope scope = scope(in.scope());
            ContractRules.requireCover(scope);
            requireWithinReach(scope);
            c.setScope(write(scope));
        }
        LocalDate start = in.startDate() != null ? in.startDate() : c.getStartDate();
        LocalDate end = in.endDate() != null ? in.endDate() : c.getEndDate();
        ContractRules.requireDates(start, end);
        boolean renewed = !end.equals(c.getEndDate());
        c.setStartDate(start);
        c.setEndDate(end);
        apply(c, in);
        if (in.active() != null) c.setActive(in.active());
        cs.save(c);
        cs.flush();
        if (renewed) {
            cs.sql("UPDATE service_contract SET expiry_reminded_days = NULL WHERE id = :id").param("id", c.getId()).update();
        }
        return get(c.getId());
    }

    private void apply(ServiceContract c, ContractIn in) {
        if (in.value() != null) c.setValue(MaintenanceRules.money(in.value()));
        if (in.currency() != null) {
            String cur = in.currency().strip().toUpperCase(Locale.ROOT);
            if (!cur.matches("^[A-Z]{3}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "Use a 3-letter currency code.", "CURRENCY_INVALID");
            c.setCurrency(cur);
        }
        if (in.paymentTerms() != null) c.setPaymentTerms(MaintenanceRules.note(in.paymentTerms(), 500));
        if (in.visitsPerYear() != null) {
            if (in.visitsPerYear() < 0 || in.visitsPerYear() > 365) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Visits a year: 0 to 365.", "VISITS_INVALID");
            }
            c.setVisitsPerYear(in.visitsPerYear());
        }
        if (in.targets() != null) c.setTargets(MaintenanceSettingsService.JSON.writeValueAsString(MaintenanceRules.targets(in.targets())));
        if (in.partsIncluded() != null) c.setPartsIncluded(in.partsIncluded());
        if (in.notes() != null) c.setNotes(MaintenanceRules.note(in.notes(), 2000));
    }

    // ---- documents (the contract, its schedules: evidence)

    /** {@code GET /service-contracts/{id}/documents}. */
    public List<com.pointregister.media.application.MediaService.MediaView> documents(UUID id) {
        return media.listFor(MEDIA_TARGET, contract(id).getId());
    }

    /** {@code POST /service-contracts/{id}/documents}: the caller's own uploaded files, attached to the contract. 404 {@code MEDIA_NOT_FOUND}. */
    @Transactional
    public List<com.pointregister.media.application.MediaService.MediaView> attach(UUID id, List<UUID> mediaIds) {
        ServiceContract c = contract(id);
        if (mediaIds == null || mediaIds.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the files.", "MEDIA_REQUIRED");
        if (mediaIds.size() > 20) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 20 files at a time.", "TOO_MANY_FILES");
        for (UUID m : new LinkedHashSet<>(mediaIds)) if (m != null) media.attach(m, MEDIA_TARGET, c.getId(), true);
        return media.listFor(MEDIA_TARGET, c.getId());
    }

    // ---- ContractCover (the work orders)

    @Override
    public Optional<Cover> coverFor(UUID assetId, UUID vendorId) {
        AssetLedger.AssetRef a = ledger.find(assetId);
        return covering(a, vendorId, AppTime.today()).stream().findFirst().map(r -> cover(r.contract()));
    }

    @Override
    public Optional<Cover> cover(UUID contractId) {
        if (contractId == null) return Optional.empty();
        ServiceContract c = ServiceContract.query(cs.getEm()).where(ServiceContract._id, contractId).andWhereIsNull(ServiceContract._deletedAt).execute();
        if (c == null || !ContractRules.running(c.isActive(), c.getStartDate(), c.getEndDate(), AppTime.today())) return Optional.empty();
        return Optional.of(cover(c));
    }

    private Cover cover(ServiceContract c) {
        return new Cover(c.getId(), c.getVendorId(), MaintenanceSettingsService.parseTargets(c.getTargets()), c.isPartsIncluded());
    }

    private record Ranked(ServiceContract contract, int match) {
    }

    /** The contracts running on {@code day} that cover the asset (for the vendor, when given), closest first. */
    private List<Ranked> covering(AssetLedger.AssetRef a, UUID vendorId, LocalDate day) {
        List<UUID> categoryLineage = cs.sql("""
                        SELECT c.id FROM asset_category c, asset_category me
                        WHERE me.id = :cat AND me.path <@ c.path AND c.deleted_at IS NULL ORDER BY nlevel(c.path) DESC""")
                .param("cat", a.categoryId()).list(r -> (UUID) r.get(0));
        List<UUID> branchLineage = cs.sql("""
                        SELECT b.id FROM branch b, branch me WHERE me.id = :branch AND me.path <@ b.path ORDER BY nlevel(b.path) DESC""")
                .param("branch", a.branchId()).list(r -> (UUID) r.get(0));
        List<Ranked> out = new ArrayList<>();
        for (ServiceContract c : ServiceContract.query(cs.getEm()).whereIsNull(ServiceContract._deletedAt).andWhere(ServiceContract._active, true).list()) {
            if (vendorId != null && !vendorId.equals(c.getVendorId())) continue;
            if (!ContractRules.running(c.isActive(), c.getStartDate(), c.getEndDate(), day)) continue;
            int m = ContractRules.match(read(c.getScope()), a.id(), categoryLineage, branchLineage);
            if (m > 0) out.add(new Ranked(c, m));
        }
        out.sort(Comparator.comparingInt(Ranked::match).reversed().thenComparing(r -> r.contract().getStartDate(), Comparator.reverseOrder()));
        return out;
    }

    // ---- helpers

    /** The contract, if the caller may see it; 404 {@code CONTRACT_NOT_FOUND}. */
    ServiceContract contract(UUID id) {
        ServiceContract c = id == null ? null : ServiceContract.query(cs.getEm()).where(ServiceContract._id, id)
                .andWhereIsNull(ServiceContract._deletedAt).execute();
        if (c == null || !visible(c)) throw new ApiError(HttpStatus.NOT_FOUND, "Service contract not found", "CONTRACT_NOT_FOUND");
        return c;
    }

    /**
     * A contract naming no branch is the whole organisation's; one naming branches is seen where one is reached. A
     * member limited to some sectors sees those covering an asset or category of theirs.
     */
    private boolean visible(ServiceContract c) {
        ContractRules.Scope s = read(c.getScope());
        if (!inSectors(s)) return false;
        Set<UUID> named = s.branchIds();
        if (named.isEmpty()) return true;
        BranchScope scope = access.scope();
        if (scope.all()) return true;
        for (UUID b : named) {
            try {
                branches.getReachable(b);
                return true;
            } catch (ApiError e) {
                // not this one
            }
        }
        return false;
    }

    /** Whether the scope covers something in the caller's sectors (always, for a member not limited to some). */
    private boolean inSectors(ContractRules.Scope s) {
        com.pointregister.access.application.SectorScope sectors = access.sectorScope();
        if (sectors.all()) return true;
        Set<String> mine = new HashSet<>(sectors.codes());
        List<UUID> categories = List.copyOf(s.categoryIds());
        List<UUID> assets = List.copyOf(s.assetIds());
        if (!categories.isEmpty() && cs.sql("SELECT sector_code FROM asset_category WHERE id IN (:ids)").param("ids", categories)
                .list(r -> r.getString(0)).stream().anyMatch(mine::contains)) return true;
        return !assets.isEmpty() && cs.sql("SELECT sector_code FROM asset WHERE id IN (:ids)").param("ids", assets)
                .list(r -> r.getString(0)).stream().anyMatch(mine::contains);
    }

    /**
     * What a member may make a contract cover: one limited to some branches names branches (all of them within reach),
     * so it never sets the vendor and targets of the others' work (400 {@code BRANCHES_REQUIRED}); one limited to some
     * sectors names categories and assets of theirs (404 {@code CATEGORY_NOT_FOUND}).
     */
    private void requireWithinReach(ContractRules.Scope s) {
        if (!access.scope().all() && s.branchIds().isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Name the branches the contract applies in.", "BRANCHES_REQUIRED");
        }
        com.pointregister.access.application.SectorScope sectors = access.sectorScope();
        if (!sectors.all() && !s.categoryIds().isEmpty()) {
            Set<String> mine = new HashSet<>(sectors.codes());
            boolean outside = cs.sql("SELECT sector_code FROM asset_category WHERE id IN (:ids)").param("ids", List.copyOf(s.categoryIds()))
                    .list(r -> r.getString(0)).stream().anyMatch(code -> !mine.contains(code));
            if (outside) throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
        }
    }

    private UUID vendor(UUID id) {
        ThirdPartyService.ThirdPartyView v = thirdParties.get(id);
        if (!v.active()) throw new ApiError(HttpStatus.CONFLICT, "This vendor is closed.", "THIRD_PARTY_CLOSED");
        return v.id();
    }

    private String number(String value, UUID vendorId, UUID self) {
        String n = value == null ? "" : value.strip();
        if (n.isEmpty() || n.length() > 60) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the contract number (at most 60 characters).", "NUMBER_REQUIRED");
        long taken = cs.sql("""
                        SELECT count(*) FROM service_contract WHERE organisation_id = :org AND vendor_id = :vendor AND lower(number) = lower(:n)
                        AND deleted_at IS NULL AND (CAST(:self AS uuid) IS NULL OR id <> CAST(:self AS uuid))""")
                .param("org", CurrentUser.organisationId()).param("vendor", vendorId).param("n", n)
                .param("self", self == null ? null : self.toString()).scalar(Long.class);
        if (taken > 0) throw new ApiError(HttpStatus.CONFLICT, "This vendor already has a contract " + n + ".", "NUMBER_TAKEN");
        return n;
    }

    /** The scope, each id checked: assets reachable, categories and branches of the organisation (404 otherwise). */
    private ContractRules.Scope scope(ScopeIn in) {
        if (in == null) return new ContractRules.Scope(Set.of(), Set.of(), Set.of());
        Set<UUID> assets = ids(in.assetIds());
        Set<UUID> categories = ids(in.categoryIds());
        Set<UUID> branchIds = ids(in.branchIds());
        assets.forEach(ledger::reachable);
        if (!categories.isEmpty()) {
            long found = cs.sql("SELECT count(*) FROM asset_category WHERE id IN (:ids) AND deleted_at IS NULL").param("ids", List.copyOf(categories))
                    .scalar(Long.class);
            if (found != categories.size()) throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
        }
        for (UUID b : branchIds) {
            try {
                branches.getReachable(b);
            } catch (ApiError e) {
                throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
            }
        }
        return new ContractRules.Scope(assets, categories, branchIds);
    }

    private static Set<UUID> ids(List<UUID> list) {
        Set<UUID> out = new LinkedHashSet<>();
        if (list != null) list.stream().filter(Objects::nonNull).forEach(out::add);
        if (out.size() > 1000) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 1000 ids in a scope list.", "SCOPE_TOO_LARGE");
        return out;
    }

    static ContractRules.Scope read(String json) {
        if (json == null || json.isBlank()) return new ContractRules.Scope(Set.of(), Set.of(), Set.of());
        Map<String, List<UUID>> m = MaintenanceSettingsService.JSON.readValue(json, SCOPE);
        return new ContractRules.Scope(set(m.get("assetIds")), set(m.get("categoryIds")), set(m.get("branchIds")));
    }

    private static Set<UUID> set(List<UUID> l) {
        return l == null ? Set.of() : new LinkedHashSet<>(l);
    }

    private static String write(ContractRules.Scope s) {
        Map<String, List<UUID>> m = new LinkedHashMap<>();
        m.put("assetIds", List.copyOf(s.assetIds()));
        m.put("categoryIds", List.copyOf(s.categoryIds()));
        m.put("branchIds", List.copyOf(s.branchIds()));
        return MaintenanceSettingsService.JSON.writeValueAsString(m);
    }

    private List<ContractView> views(List<ServiceContract> list) {
        if (list.isEmpty()) return List.of();
        LocalDate today = AppTime.today();
        Map<UUID, String> vendors = new HashMap<>();
        cs.sql("SELECT id, name FROM third_party WHERE id IN (:ids)").param("ids", list.stream().map(ServiceContract::getVendorId).distinct().toList())
                .list(r -> vendors.put((UUID) r.get(0), r.getString(1)));
        Map<UUID, Performance> perf = performance(list.stream().map(ServiceContract::getId).toList(), today);
        return list.stream().map(c -> {
            ContractRules.Scope s = read(c.getScope());
            return new ContractView(c.getId(), c.getVendorId(), vendors.get(c.getVendorId()), c.getNumber(),
                    new ScopeIn(List.copyOf(s.assetIds()), List.copyOf(s.categoryIds()), List.copyOf(s.branchIds())), c.getStartDate(),
                    c.getEndDate(), java.time.temporal.ChronoUnit.DAYS.between(today, c.getEndDate()),
                    ContractRules.running(c.isActive(), c.getStartDate(), c.getEndDate(), today), c.getValue(), c.getCurrency(),
                    c.getPaymentTerms(), c.getVisitsPerYear(), MaintenanceSettingsService.parseTargets(c.getTargets()), c.isPartsIncluded(),
                    c.getNotes(), c.isActive(), perf.getOrDefault(c.getId(), new Performance(0, 0, 0, 0, 0, 0, BigDecimal.ZERO, 0)),
                    c.getVersion());
        }).toList();
    }

    /** The caller's reach on work orders {@code w}: their branches and sectors (a contract's figures count only those). */
    private String reachSql() {
        List<String> w = new ArrayList<>();
        if (!access.scope().all()) w.add("w.branch_id IN (:reach)");
        if (!access.sectorScope().all()) w.add("w.sector_code IN (:sectors)");
        return w.isEmpty() ? "true" : String.join(" AND ", w);
    }

    private Map<String, Object> reachParams() {
        Map<String, Object> p = new HashMap<>();
        BranchScope scope = access.scope();
        if (!scope.all()) {
            List<UUID> ids = branches.reachableIds(scope);
            p.put("reach", ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
        }
        com.pointregister.access.application.SectorScope sectors = access.sectorScope();
        if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            p.put("sectors", codes.isEmpty() ? List.of("") : codes);
        }
        return p;
    }

    /** Each contract's work orders and their targets met or missed; the visits this calendar year (its completed work). */
    private Map<UUID, Performance> performance(List<UUID> contractIds, LocalDate today) {
        Map<UUID, Performance> out = new HashMap<>();
        cs.sql("""
                        SELECT w.contract_id, count(*) AS n,
                               count(*) FILTER (WHERE w.status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')) AS open_n,
                               count(*) FILTER (WHERE w.sla_response_met) AS r_met, count(*) FILTER (WHERE w.sla_response_met = false) AS r_missed,
                               count(*) FILTER (WHERE w.sla_resolution_met) AS c_met, count(*) FILTER (WHERE w.sla_resolution_met = false) AS c_missed,
                               COALESCE(sum((SELECT COALESCE(sum(l.amount), 0) FROM work_order_labour l WHERE l.work_order_id = w.id AND l.deleted_at IS NULL)
                                          + (SELECT COALESCE(sum(c.amount), 0) FROM work_order_cost c WHERE c.work_order_id = w.id AND c.deleted_at IS NULL)), 0) AS cost,
                               count(*) FILTER (WHERE w.completed_at >= :yearStart) AS visits
                        FROM work_order w WHERE w.contract_id IN (:ids) AND w.deleted_at IS NULL AND\s""" + reachSql() + " " + """
                        GROUP BY w.contract_id""")
                .params(reachParams())
                .param("ids", contractIds)
                .param("yearStart", today.withDayOfYear(1).atStartOfDay().atOffset(java.time.ZoneOffset.UTC))
                .list(r -> out.put((UUID) r.get(0), new Performance(r.getLong(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5),
                        r.getLong(6), (BigDecimal) r.get(7), r.getLong(8).intValue())));
        return out;
    }
}
