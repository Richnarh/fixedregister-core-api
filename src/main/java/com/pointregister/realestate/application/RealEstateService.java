package com.pointregister.realestate.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.application.FaultRequestService;
import com.pointregister.maintenance.application.FaultRules;
import com.pointregister.media.application.MediaService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.realestate.domain.ReDocument;
import com.pointregister.realestate.domain.ReLease;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The Real Estate and Facilities pack's features, each behind its sector feature (404 {@code FEATURE_NOT_ENABLED}
 * otherwise; rows already made stay readable):
 * <ul>
 *   <li>PROPERTY_TREE: the locations as property, block, floor and unit, each with who occupies it, what stands there,
 *       its documents and open faults; and the units' leases;</li>
 *   <li>TENANT_FAULTS: a lease's tenant link, opening a page where the tenant reports a fault on their unit without an
 *       account (the fault inbox of Phase 6 receives it);</li>
 *   <li>DOCUMENT_VAULT: a property's documents (title deeds, permits, insurance) with their files and expiry.</li>
 * </ul>
 * Reach: a location's branch must be in the caller's reach.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class RealEstateService {
    static final String MEDIA_TARGET = "re_document";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final SectorFeatures features;
    private final MediaService media;
    private final FaultRequestService faults;
    private final TransactionTemplate system;
    private final String webUrl;
    private final String ipSalt;

    public RealEstateService(CrudService cs, AccessService access, BranchService branches, SectorFeatures features, MediaService media,
                             FaultRequestService faults, PlatformTransactionManager tm, @Value("${app.web-url}") String webUrl,
                             @Value("${maintenance.public-faults.ip-salt:${auth.mfa.encryption-key:point-register}}") String ipSalt) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.features = features;
        this.media = media;
        this.faults = faults;
        this.system = new TransactionTemplate(tm);
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
        this.ipSalt = ipSalt;
    }

    // ---- records

    public record LeaseSummary(UUID id, String tenantName, LocalDate endsOn, BigDecimal rentAmount, ReLease.RentPeriod rentPeriod,
                               RealEstateRules.LeaseState state) {
    }

    /** A place in the property tree: its occupancy rolled up from the units below it. */
    public record Node(UUID id, UUID parentId, String type, String code, String name, UUID branchId, int units, int let, int vacant,
                       BigDecimal monthlyRent, int assets, int documents, int openFaults, LeaseSummary lease, List<Node> children) {
    }

    public record LeaseIn(Long version, UUID locationId, String tenantName, String tenantPhone, String tenantEmail, LocalDate startsOn,
                          LocalDate endsOn, BigDecimal rentAmount, ReLease.RentPeriod rentPeriod, String currency, BigDecimal deposit, String notes,
                          Boolean clearDeposit) {
    }

    public record LeaseEnd(Long version, LocalDate endedOn, String note) {
    }

    public record LeaseView(UUID id, UUID locationId, String locationName, String locationCode, String tenantName, String tenantPhone,
                            String tenantEmail, LocalDate startsOn, LocalDate endsOn, BigDecimal rentAmount, ReLease.RentPeriod rentPeriod,
                            String currency, BigDecimal monthlyRent, BigDecimal deposit, ReLease.Status status, RealEstateRules.LeaseState state,
                            LocalDate endedOn, String notes, boolean tenantLink, OffsetDateTime tenantLinkAt, long version) {
    }

    /** The tenant link, shown once: only its hash is kept. */
    public record TenantLink(String token, String url) {
    }

    public record DocumentIn(Long version, UUID locationId, ReDocument.DocType docType, String title, String reference, LocalDate issuedOn,
                             LocalDate expiresOn, UUID mediaId, String notes, Boolean clearIssuedOn, Boolean clearExpiresOn) {
    }

    public record DocumentView(UUID id, UUID locationId, String locationName, ReDocument.DocType docType, String title, String reference,
                               LocalDate issuedOn, LocalDate expiresOn, RealEstateRules.ExpiryState expiry, UUID mediaId, String fileName,
                               String contentType, String notes, String createdBy, long version) {
    }

    /** The tenant's page: their unit, and the assets there they may report a fault on. */
    public record TenantPage(String property, String unit, String tenantName, List<TenantAsset> assets) {
    }

    public record TenantAsset(UUID id, String name, String code, String where) {
    }

    public record TenantFault(UUID assetId, String description, Boolean usable, String name, String phone) {
    }

    public record TenantReported(String reference) {
    }

    // ---- the property tree

    /**
     * {@code GET /real-estate/tree}: the open locations in reach (a branch and those below it), as a tree, each with its
     * occupancy rolled up, its own assets, documents, open faults and active lease.
     */
    public List<Node> tree(UUID branchId) {
        require("PROPERTY_TREE", "Property tree");
        List<UUID> within = within(branchId);
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE l.deleted_at IS NULL AND l.status = 'ACTIVE'");
        if (within != null) {
            if (within.isEmpty()) return List.of();
            where.append(" AND l.branch_id IN (:branches)");
            p.put("branches", within);
        }
        record Loc(UUID id, UUID parent, String type, String code, String name, UUID branch, int assets, int documents, int faults) {
        }
        List<Loc> locations = cs.sql("""
                        SELECT l.id AS id, l.parent_id AS parent_id, l.type AS type, l.code AS code, l.name AS name, l.branch_id AS branch_id,
                               (SELECT count(*) FROM asset a WHERE a.location_id = l.id AND a.deleted_at IS NULL
                                    AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')) AS assets,
                               (SELECT count(*) FROM re_document d WHERE d.location_id = l.id AND d.deleted_at IS NULL) AS documents,
                               (SELECT count(*) FROM fault_request f JOIN asset a ON a.id = f.asset_id
                                    WHERE a.location_id = l.id AND f.status = 'NEW' AND f.deleted_at IS NULL) AS faults
                        FROM location l """ + where + " ORDER BY l.path")
                .params(p)
                .list(r -> new Loc((UUID) r.get(0), (UUID) r.get(1), r.getString(2), r.getString(3), r.getString(4), (UUID) r.get(5),
                        ((Number) r.get(6)).intValue(), ((Number) r.get(7)).intValue(), ((Number) r.get(8)).intValue()));
        Map<UUID, ReLease> leases = new HashMap<>();
        ReLease.query(cs.getEm()).where(ReLease._status, ReLease.Status.ACTIVE).andWhereIsNull(ReLease._deletedAt).list()
                .forEach(l -> leases.put(l.getLocationId(), l));
        LocalDate today = AppTime.today();
        Map<UUID, List<Loc>> byParent = new LinkedHashMap<>();
        Set<UUID> ids = new HashSet<>();
        locations.forEach(l -> ids.add(l.id()));
        List<Loc> roots = new ArrayList<>();
        for (Loc l : locations) {
            // a place whose parent is out of reach (or closed) shows at the top
            if (l.parent() == null || !ids.contains(l.parent())) roots.add(l);
            else byParent.computeIfAbsent(l.parent(), k -> new ArrayList<>()).add(l);
        }
        java.util.function.Function<Loc, Node> build = new java.util.function.Function<>() {
            @Override
            public Node apply(Loc l) {
                List<Node> children = byParent.getOrDefault(l.id(), List.of()).stream().map(this).toList();
                ReLease lease = leases.get(l.id());
                boolean unit = "ROOM".equals(l.type()) || lease != null;
                int units = unit ? 1 : 0, let = unit && lease != null ? 1 : 0;
                BigDecimal rent = lease == null ? BigDecimal.ZERO : RealEstateRules.monthly(lease.getRentAmount(), lease.getRentPeriod());
                for (Node c : children) {
                    units += c.units();
                    let += c.let();
                    rent = rent.add(c.monthlyRent());
                }
                LeaseSummary summary = lease == null ? null : new LeaseSummary(lease.getId(), lease.getTenantName(), lease.getEndsOn(),
                        lease.getRentAmount(), lease.getRentPeriod(), RealEstateRules.leaseState(lease.getStatus(), lease.getEndsOn(), today));
                return new Node(l.id(), l.parent(), l.type(), l.code(), l.name(), l.branch(), units, let, units - let, rent, l.assets(),
                        l.documents(), l.faults(), summary, children);
            }
        };
        return roots.stream().map(build).toList();
    }

    // ---- leases

    /** {@code GET /real-estate/leases}: in reach; a status, a branch (and those below), ending within so many days. */
    public List<LeaseView> leases(ReLease.Status status, UUID branchId, Integer endingWithin) {
        require("PROPERTY_TREE", "Leases");
        Set<UUID> places = placesWithin(branchId);
        LocalDate today = AppTime.today();
        return ReLease.query(cs.getEm()).whereIsNull(ReLease._deletedAt).orderByAsc(ReLease._endsOn).list().stream()
                .filter(l -> places.contains(l.getLocationId()))
                .filter(l -> status == null || l.getStatus() == status)
                .filter(l -> endingWithin == null || (l.getStatus() == ReLease.Status.ACTIVE && !l.getEndsOn().isAfter(today.plusDays(endingWithin))))
                .map(l -> leaseView(l, today)).toList();
    }

    public LeaseView lease(UUID id) {
        return leaseView(leaseInReach(id), AppTime.today());
    }

    /**
     * {@code POST /real-estate/leases}: a unit's lease. 400 {@code LOCATION_REQUIRED}, {@code TENANT_REQUIRED},
     * {@code DATES_INVALID}, {@code AMOUNT_INVALID}, {@code CURRENCY_INVALID}; 404 {@code LOCATION_NOT_FOUND}; 409
     * {@code UNIT_LET} (an active lease there already).
     */
    @Transactional
    public LeaseView createLease(LeaseIn in) {
        require("PROPERTY_TREE", "Leases");
        if (in == null || in.locationId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the unit.", "LOCATION_REQUIRED");
        UUID location = locationInReach(in.locationId());
        // the unit's row locked: two leases at once on one unit see each other
        cs.sql("SELECT id FROM location WHERE id = :id FOR UPDATE").param("id", location).list(r -> r.get(0));
        boolean let = ReLease.query(cs.getEm()).where(ReLease._locationId, location).andWhere(ReLease._status, ReLease.Status.ACTIVE)
                .andWhereIsNull(ReLease._deletedAt).count() > 0;
        if (let) throw new ApiError(HttpStatus.CONFLICT, "This unit has an active lease: end it first.", "UNIT_LET");
        ReLease l = new ReLease();
        l.setId(JavaUtils.genId());
        l.setOrganisationId(CurrentUser.organisationId());
        l.setLocationId(location);
        applyLease(l, in, true);
        cs.save(l);
        cs.flush();
        return leaseView(l, AppTime.today());
    }

    /** {@code PATCH /real-estate/leases/{id}}: as create; a new end date is reminded about afresh. 409 {@code VERSION_CONFLICT}, {@code LEASE_ENDED}. */
    @Transactional
    public LeaseView updateLease(UUID id, LeaseIn in) {
        ReLease l = leaseInReach(id);
        lock(l, in == null ? null : in.version());
        if (l.getStatus() != ReLease.Status.ACTIVE) throw new ApiError(HttpStatus.CONFLICT, "This lease has ended.", "LEASE_ENDED");
        applyLease(l, in, false);
        cs.save(l);
        cs.flush();
        return leaseView(l, AppTime.today());
    }

    /** {@code POST /real-estate/leases/{id}/end}: the tenant leaves; the unit is vacant and the tenant link stops. */
    @Transactional
    public LeaseView endLease(UUID id, LeaseEnd in) {
        ReLease l = leaseInReach(id);
        lock(l, in == null ? null : in.version());
        if (l.getStatus() != ReLease.Status.ACTIVE) throw new ApiError(HttpStatus.CONFLICT, "This lease has ended.", "LEASE_ENDED");
        LocalDate ended = in.endedOn() == null ? AppTime.today() : in.endedOn();
        if (ended.isBefore(l.getStartsOn())) throw new ApiError(HttpStatus.BAD_REQUEST, "It ends after it starts.", "DATES_INVALID");
        l.setStatus(ReLease.Status.ENDED);
        l.setEndedOn(ended);
        l.setTenantTokenHash(null);
        if (in.note() != null) l.setNotes(RealEstateRules.text(in.note(), 1000, "TEXT_TOO_LONG"));
        cs.save(l);
        cs.flush();
        return leaseView(l, AppTime.today());
    }

    /**
     * {@code POST /real-estate/leases/{id}/tenant-link}: a new link for the tenant's fault page (the old one stops). Shown
     * once: only its hash is kept. 409 {@code LEASE_ENDED}.
     */
    @Transactional
    public TenantLink tenantLink(UUID id) {
        require("TENANT_FAULTS", "Tenant fault page");
        ReLease l = leaseInReach(id);
        cs.getEm().refresh(l, LockModeType.PESSIMISTIC_WRITE);
        if (l.getStatus() != ReLease.Status.ACTIVE) throw new ApiError(HttpStatus.CONFLICT, "This lease has ended.", "LEASE_ENDED");
        String token = FaultRules.newToken(RANDOM);
        l.setTenantTokenHash(FaultRules.hash(token));
        l.setTenantLinkAt(AppTime.now());
        cs.save(l);
        cs.flush();
        return new TenantLink(token, webUrl + "/tenant/" + token);
    }

    /** {@code DELETE /real-estate/leases/{id}/tenant-link}: the link stops working. */
    @Transactional
    public LeaseView revokeTenantLink(UUID id) {
        ReLease l = leaseInReach(id);
        cs.getEm().refresh(l, LockModeType.PESSIMISTIC_WRITE);
        l.setTenantTokenHash(null);
        cs.save(l);
        cs.flush();
        return leaseView(l, AppTime.today());
    }

    private void applyLease(ReLease l, LeaseIn in, boolean create) {
        if (create || in.tenantName() != null) {
            l.setTenantName(RealEstateRules.required(in.tenantName(), 160, "TENANT_REQUIRED", "Name the tenant."));
        }
        if (in.tenantPhone() != null) l.setTenantPhone(RealEstateRules.text(in.tenantPhone(), 30, "PHONE_INVALID"));
        if (in.tenantEmail() != null) l.setTenantEmail(RealEstateRules.text(in.tenantEmail(), 254, "EMAIL_INVALID"));
        LocalDate starts = in.startsOn() != null ? in.startsOn() : l.getStartsOn();
        LocalDate ends = in.endsOn() != null ? in.endsOn() : l.getEndsOn();
        if (starts == null || ends == null || ends.isBefore(starts)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give the start and the end of the lease (the end after the start).", "DATES_INVALID");
        }
        if (!ends.equals(l.getEndsOn())) l.setAlertedFor(null);
        l.setStartsOn(starts);
        l.setEndsOn(ends);
        if (create || in.rentAmount() != null) {
            if (in.rentAmount() == null || in.rentAmount().signum() < 0) throw new ApiError(HttpStatus.BAD_REQUEST, "Give the rent.", "AMOUNT_INVALID");
            l.setRentAmount(in.rentAmount().setScale(2, RoundingMode.HALF_UP));
        }
        if (in.rentPeriod() != null) l.setRentPeriod(in.rentPeriod());
        if (in.currency() != null) l.setCurrency(RealEstateRules.currency(in.currency()));
        if (Boolean.TRUE.equals(in.clearDeposit())) {
            l.setDeposit(null);
        } else if (in.deposit() != null) {
            if (in.deposit().signum() < 0) throw new ApiError(HttpStatus.BAD_REQUEST, "Not below zero.", "AMOUNT_INVALID");
            l.setDeposit(in.deposit().setScale(2, RoundingMode.HALF_UP));
        }
        if (in.notes() != null) l.setNotes(RealEstateRules.text(in.notes(), 1000, "TEXT_TOO_LONG"));
    }

    // ---- the document vault

    /** {@code GET /real-estate/documents}: in reach; a place (and those below it), a type, expiring within so many days, a branch. */
    public List<DocumentView> documents(UUID locationId, ReDocument.DocType type, Integer expiringWithin, UUID branchId) {
        require("DOCUMENT_VAULT", "Document vault");
        Set<UUID> places = locationId == null ? placesWithin(branchId) : subtree(locationInReach(locationId));
        LocalDate today = AppTime.today();
        List<ReDocument> rows = ReDocument.query(cs.getEm()).whereIsNull(ReDocument._deletedAt).orderByAsc(ReDocument._title).list().stream()
                .filter(d -> places.contains(d.getLocationId()))
                .filter(d -> type == null || d.getDocType() == type)
                .filter(d -> expiringWithin == null || (d.getExpiresOn() != null && !d.getExpiresOn().isAfter(today.plusDays(expiringWithin))))
                .toList();
        return documentViews(rows, today);
    }

    public DocumentView document(UUID id) {
        return documentViews(List.of(documentInReach(id)), AppTime.today()).getFirst();
    }

    /**
     * {@code POST /real-estate/documents}: a document filed against a place, its uploaded file attached (locked). 400
     * {@code LOCATION_REQUIRED}, {@code TYPE_REQUIRED}, {@code TITLE_REQUIRED}, {@code FILE_REQUIRED}, {@code DATES_INVALID};
     * 404 {@code LOCATION_NOT_FOUND}; then the file's checks.
     */
    @Transactional
    public DocumentView fileDocument(DocumentIn in) {
        require("DOCUMENT_VAULT", "Document vault");
        if (in == null || in.locationId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the place it belongs to.", "LOCATION_REQUIRED");
        if (in.docType() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the kind of document.", "TYPE_REQUIRED");
        if (in.mediaId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Attach the uploaded file.", "FILE_REQUIRED");
        ReDocument d = new ReDocument();
        d.setId(JavaUtils.genId());
        d.setOrganisationId(CurrentUser.organisationId());
        d.setLocationId(locationInReach(in.locationId()));
        d.setDocType(in.docType());
        d.setMediaId(in.mediaId());
        applyDocument(d, in, true);
        cs.save(d);
        cs.flush();
        media.attach(in.mediaId(), MEDIA_TARGET, d.getId(), true);
        return documentViews(List.of(d), AppTime.today()).getFirst();
    }

    /** {@code PATCH /real-estate/documents/{id}}: its details (a new expiry is reminded about afresh). 409 {@code VERSION_CONFLICT}. */
    @Transactional
    public DocumentView updateDocument(UUID id, DocumentIn in) {
        ReDocument d = documentInReach(id);
        lock(d, in == null ? null : in.version());
        if (in.docType() != null) d.setDocType(in.docType());
        applyDocument(d, in, false);
        cs.save(d);
        cs.flush();
        return documentViews(List.of(d), AppTime.today()).getFirst();
    }

    private void applyDocument(ReDocument d, DocumentIn in, boolean create) {
        if (create || in.title() != null) d.setTitle(RealEstateRules.required(in.title(), 200, "TITLE_REQUIRED", "Give the document a title."));
        if (in.reference() != null) d.setReference(RealEstateRules.text(in.reference(), 100, "TEXT_TOO_LONG"));
        if (Boolean.TRUE.equals(in.clearIssuedOn())) d.setIssuedOn(null);
        else if (in.issuedOn() != null) d.setIssuedOn(in.issuedOn());
        if (Boolean.TRUE.equals(in.clearExpiresOn())) {
            d.setExpiresOn(null);
            d.setAlertedFor(null);
        } else if (in.expiresOn() != null) {
            if (!in.expiresOn().equals(d.getExpiresOn())) d.setAlertedFor(null);
            d.setExpiresOn(in.expiresOn());
        }
        if (d.getIssuedOn() != null && d.getExpiresOn() != null && d.getExpiresOn().isBefore(d.getIssuedOn())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "It expires after it is issued.", "DATES_INVALID");
        }
        if (in.notes() != null) d.setNotes(RealEstateRules.text(in.notes(), 1000, "TEXT_TOO_LONG"));
    }

    /** For the media hook: whether the signed-in person can see this document (its place in reach). */
    boolean canSeeDocument(UUID id) {
        try {
            documentInReach(id);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }

    // ---- the tenant's page (no sign-in)

    /** {@code GET /public/tenant/{token}}: the tenant's unit and its assets. 404 for anything else. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TenantPage tenantPage(String token) {
        Target t = target(token);
        return SystemContext.run(() -> system.execute(s -> {
            TenantSession.bind(cs.getEm(), t.organisationId(), null);
            ReLease l = openLease(t);
            return new TenantPage(property(l.getLocationId()), locationName(l.getLocationId()), l.getTenantName(), tenantAssets(l.getLocationId()));
        }));
    }

    /**
     * {@code POST /public/tenant/{token}/faults}: the tenant's fault, on an asset of their unit, into the fault inbox. 400
     * {@code ASSET_REQUIRED}, {@code DESCRIPTION_REQUIRED}, {@code USABLE_REQUIRED}, {@code NAME_TOO_LONG},
     * {@code PHONE_INVALID}; 404 (the token, or an asset not of the unit).
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TenantReported tenantFault(String token, TenantFault in, String ip) {
        Target t = target(token);
        String description = FaultRules.description(in == null ? null : in.description());
        boolean usable = FaultRules.usable(in.usable());
        String name = FaultRules.reporterName(in.name());
        String phone = FaultRules.reporterPhone(in.phone());
        if (in.assetId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose what is faulty.", "ASSET_REQUIRED");
        return SystemContext.run(() -> system.execute(s -> {
            TenantSession.bind(cs.getEm(), t.organisationId(), null);
            ReLease l = openLease(t);
            boolean ofUnit = tenantAssets(l.getLocationId()).stream().anyMatch(a -> a.id().equals(in.assetId()));
            if (!ofUnit) throw notFound();
            String reference = faults.fromTenant(t.organisationId(), in.assetId(), description, usable, name == null ? l.getTenantName() : name,
                    phone, FaultRules.ipHash(ipSalt, ip), locationName(l.getLocationId()));
            return new TenantReported(reference);
        }));
    }

    private record Target(UUID organisationId, UUID leaseId) {
    }

    private Target target(String token) {
        if (!FaultRules.looksLikeToken(token)) throw notFound();
        Target t = SystemContext.run(() -> system.execute(s -> cs.sql("SELECT organisation_id, lease_id FROM re_lease_by_token(:hash)")
                .param("hash", FaultRules.hash(token))
                .list(r -> new Target((UUID) r.get(0), (UUID) r.get(1))).stream().findFirst().orElse(null)));
        if (t == null) throw notFound();
        return t;
    }

    /** The lease, still active, and the organisation still has the tenant fault page (404 otherwise). */
    private ReLease openLease(Target t) {
        if (!features.of(t.organisationId()).contains("TENANT_FAULTS")) throw notFound();
        ReLease l = ReLease.query(cs.getEm()).where(ReLease._id, t.leaseId()).andWhere(ReLease._status, ReLease.Status.ACTIVE)
                .andWhereIsNull(ReLease._deletedAt).execute();
        if (l == null || l.getTenantTokenHash() == null) throw notFound();
        return l;
    }

    /** The assets in the unit (and below it), and those of the places above it (the block's lift, the building's generator). */
    private List<TenantAsset> tenantAssets(UUID unit) {
        return cs.sql("""
                        SELECT a.id AS id, a.name AS name, a.code AS code, l.name AS place
                        FROM asset a JOIN location l ON l.id = a.location_id
                        JOIN location u ON u.id = :unit
                        WHERE a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')
                          AND (l.path <@ u.path OR u.path <@ l.path)
                        ORDER BY (l.path <@ u.path) DESC, a.name LIMIT 100""")
                .param("unit", unit)
                .list(r -> new TenantAsset((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3)));
    }

    private String property(UUID location) {
        String top = cs.sql("""
                        SELECT p.name AS name FROM location u JOIN location p ON u.path <@ p.path
                        WHERE u.id = :id ORDER BY p.depth LIMIT 1""")
                .param("id", location).scalar(String.class);
        return top == null ? "" : top;
    }

    private String locationName(UUID location) {
        String n = cs.sql("SELECT name FROM location WHERE id = :id").param("id", location).scalar(String.class);
        return n == null ? "" : n;
    }

    private static ApiError notFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "This tenant link does not work.", "NOT_FOUND");
    }

    // ---- helpers

    private void require(String feature, String name) {
        if (!features.enabled(feature)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "This is not part of this organisation's sectors (" + name + ").", "FEATURE_NOT_ENABLED");
        }
    }

    /** The branches in reach, narrowed to a branch and those below it; null for every branch. */
    private List<UUID> within(UUID branchId) {
        BranchScope scope = access.scope();
        List<UUID> reach = scope.all() ? null : branches.reachableIds(scope);
        if (branchId == null) return reach;
        String path = branches.getReachable(branchId).getPath();
        List<UUID> subtree = cs.sql("SELECT id FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)")
                .param("org", CurrentUser.organisationId()).param("path", path).list(r -> (UUID) r.get(0));
        return reach == null ? subtree : subtree.stream().filter(reach::contains).toList();
    }

    /** The locations of the branches in reach (narrowed to a branch). */
    private Set<UUID> placesWithin(UUID branchId) {
        List<UUID> within = within(branchId);
        if (within != null && within.isEmpty()) return Set.of();
        Map<String, Object> p = new HashMap<>();
        String where = within == null ? "" : " AND branch_id IN (:branches)";
        if (within != null) p.put("branches", within);
        return new HashSet<>(cs.sql("SELECT id FROM location WHERE deleted_at IS NULL" + where).params(p).list(r -> (UUID) r.get(0)));
    }

    /** The place and those below it. */
    private Set<UUID> subtree(UUID location) {
        return new HashSet<>(cs.sql("""
                        SELECT c.id FROM location c JOIN location p ON p.id = :id
                        WHERE c.path <@ p.path AND c.deleted_at IS NULL""")
                .param("id", location).list(r -> (UUID) r.get(0)));
    }

    /** A location in reach; 404 {@code LOCATION_NOT_FOUND}. */
    private UUID locationInReach(UUID id) {
        UUID branch = cs.sql("SELECT branch_id FROM location WHERE id = :id AND deleted_at IS NULL").param("id", id).scalar(UUID.class);
        List<UUID> reach = within(null);
        if (branch == null || (reach != null && !reach.contains(branch))) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Location not found", "LOCATION_NOT_FOUND");
        }
        return id;
    }

    private ReLease leaseInReach(UUID id) {
        ReLease l = id == null ? null : ReLease.query(cs.getEm()).where(ReLease._id, id).andWhereIsNull(ReLease._deletedAt).execute();
        if (l == null || !inReach(l.getLocationId())) throw new ApiError(HttpStatus.NOT_FOUND, "Lease not found", "LEASE_NOT_FOUND");
        return l;
    }

    private ReDocument documentInReach(UUID id) {
        ReDocument d = id == null ? null : ReDocument.query(cs.getEm()).where(ReDocument._id, id).andWhereIsNull(ReDocument._deletedAt).execute();
        if (d == null || !inReach(d.getLocationId())) throw new ApiError(HttpStatus.NOT_FOUND, "Document not found", "DOCUMENT_NOT_FOUND");
        return d;
    }

    private boolean inReach(UUID location) {
        try {
            locationInReach(location);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }

    private void lock(com.pointregister.entities.BaseModel row, Long version) {
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(row, LockModeType.PESSIMISTIC_WRITE);
        if (version != row.getVersion()) throw new ApiError(HttpStatus.CONFLICT, "Changed by someone else. Reload it.", "VERSION_CONFLICT");
    }

    private Map<UUID, String[]> places(Collection<UUID> ids) {
        Map<UUID, String[]> out = new HashMap<>();
        List<UUID> list = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (list.isEmpty()) return out;
        cs.sql("SELECT id, name, code FROM location WHERE id IN (:ids)").param("ids", list)
                .list(r -> out.put((UUID) r.get(0), new String[]{r.getString(1), r.getString(2)}));
        return out;
    }

    private LeaseView leaseView(ReLease l, LocalDate today) {
        String[] place = places(List.of(l.getLocationId())).getOrDefault(l.getLocationId(), new String[]{null, null});
        return new LeaseView(l.getId(), l.getLocationId(), place[0], place[1], l.getTenantName(), l.getTenantPhone(), l.getTenantEmail(),
                l.getStartsOn(), l.getEndsOn(), l.getRentAmount(), l.getRentPeriod(), l.getCurrency(),
                RealEstateRules.monthly(l.getRentAmount(), l.getRentPeriod()), l.getDeposit(), l.getStatus(),
                RealEstateRules.leaseState(l.getStatus(), l.getEndsOn(), today), l.getEndedOn(), l.getNotes(), l.getTenantTokenHash() != null,
                l.getTenantLinkAt(), l.getVersion());
    }

    private List<DocumentView> documentViews(List<ReDocument> rows, LocalDate today) {
        Map<UUID, String[]> place = places(rows.stream().map(ReDocument::getLocationId).toList());
        Map<UUID, MediaService.MediaView> files = new HashMap<>();
        for (ReDocument d : rows) {
            try {
                files.put(d.getMediaId(), media.get(d.getMediaId()));
            } catch (ApiError e) {
                // the file is gone: the document shows without it
            }
        }
        return rows.stream().map(d -> {
            MediaService.MediaView f = files.get(d.getMediaId());
            return new DocumentView(d.getId(), d.getLocationId(), place.getOrDefault(d.getLocationId(), new String[]{null})[0], d.getDocType(),
                    d.getTitle(), d.getReference(), d.getIssuedOn(), d.getExpiresOn(), RealEstateRules.expiry(d.getExpiresOn(), today),
                    d.getMediaId(), f == null ? null : f.fileName(), f == null ? null : f.contentType(), d.getNotes(), d.getCreatedBy(), d.getVersion());
        }).toList();
    }
}
