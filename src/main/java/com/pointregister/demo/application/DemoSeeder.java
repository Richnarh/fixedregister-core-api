package com.pointregister.demo.application;

import com.pointregister.access.application.MemberService;
import com.pointregister.access.application.PermissionCatalog;
import com.pointregister.access.domain.Membership;
import com.pointregister.approval.application.ApprovalService;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.asset.application.*;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetExit;
import com.pointregister.asset.domain.DamageReport;
import com.pointregister.catalogue.application.CategoryAdminService;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.application.SectorService;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.config.SystemContext;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.application.AuthService;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.location.api.LocationDTO;
import com.pointregister.location.application.LocationService;
import com.pointregister.location.domain.Location;
import com.pointregister.media.application.MediaService;
import com.pointregister.media.domain.Media;
import com.pointregister.movement.application.MovementService;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.movement.domain.Movement;
import com.pointregister.movement.domain.ThirdParty;
import com.pointregister.organisation.api.BranchDTO;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.stocktake.application.StocktakeService;
import com.pointregister.stocktake.domain.StocktakeLine;
import com.pointregister.stocktake.domain.StocktakeScan;
import com.pointregister.storage.ObjectStorage;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;

/**
 * Demo data for trying the whole application by hand: a separate organisation, "Ridgeview Group (Demo)", built
 * through the real services (so codes, the ledger, holds, approvals and evidence are what the app itself would write).
 * <p>
 * Runs at start-up when {@code pointregister.demo.enabled} is true: by default on every local start (the
 * {@code local} profile; {@code DEMO_DATA=false} turns it off), and with the {@code demo} profile; never with the
 * {@code staging} or {@code prod} profile. It does nothing when the demo owner already exists, so it is built once. Every demo member signs in with {@link #PASSWORD}; see
 * {@code docs/DEMO-DATA.md} for who is who and what each part of the data is for.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoSeeder {
    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    static final String PASSWORD = "Ridgeview-Demo-2026";
    static final String DOMAIN = "@ridgeview.test";
    static final String ORGANISATION = "Ridgeview Group (Demo)";

    private final CrudService cs;
    private final TransactionTemplate tx;
    private final PermissionCatalog permissions;
    private final AuthService auth;
    private final MemberService members;
    private final SectorService sectors;
    private final CategoryService categories;
    private final CategoryAdminService categoryAdmin;
    private final BranchService branches;
    private final LocationService locations;
    private final AssetService assets;
    private final CustodyService custody;
    private final ConditionService condition;
    private final ExitService exits;
    private final EvidenceService evidence;
    private final ApprovalService approvals;
    private final ThirdPartyService thirdParties;
    private final MovementService movements;
    private final StocktakeService stocktakes;
    private final MediaService media;
    private final ObjectStorage storage;
    private final org.springframework.core.env.Environment environment;

    DemoSeeder(org.springframework.core.env.Environment environment, CrudService cs, PlatformTransactionManager transactions, PermissionCatalog permissions, AuthService auth,
               MemberService members, SectorService sectors, CategoryService categories, CategoryAdminService categoryAdmin,
               BranchService branches, LocationService locations, AssetService assets, CustodyService custody,
               ConditionService condition, ExitService exits, EvidenceService evidence, ApprovalService approvals,
               ThirdPartyService thirdParties, MovementService movements, StocktakeService stocktakes, MediaService media,
               ObjectStorage storage) {
        this.environment = environment;
        this.cs = cs;
        this.tx = new TransactionTemplate(transactions);
        this.permissions = permissions;
        this.auth = auth;
        this.members = members;
        this.sectors = sectors;
        this.categories = categories;
        this.categoryAdmin = categoryAdmin;
        this.branches = branches;
        this.locations = locations;
        this.assets = assets;
        this.custody = custody;
        this.condition = condition;
        this.exits = exits;
        this.evidence = evidence;
        this.approvals = approvals;
        this.thirdParties = thirdParties;
        this.movements = movements;
        this.stocktakes = stocktakes;
        this.media = media;
        this.storage = storage;
    }

    /** A demo member: their membership and what the request context needs. */
    record Person(String key, UUID userId, UUID membershipId, String role) {
    }

    private UUID org;
    private final Map<String, Person> people = new LinkedHashMap<>();
    private final Map<String, UUID> branch = new LinkedHashMap<>();
    private final Map<String, UUID> room = new LinkedHashMap<>();
    private final List<AssetService.AssetView> created = new ArrayList<>();
    private int imageNo;

    @EventListener(ApplicationReadyEvent.class)
    void seed() {
        // never next to real data
        if (environment.matchesProfiles("prod", "staging")) {
            log.error("Demo data is not made with the prod or staging profile; nothing done");
            return;
        }
        String ownerEmail = "owner" + DOMAIN;
        Boolean exists = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT count(*) > 0 FROM app_user WHERE email = :e")
                .param("e", ownerEmail).scalar(Boolean.class)));
        if (Boolean.TRUE.equals(exists)) {
            log.info("Demo data: {} already exists, nothing to do", ownerEmail);
            return;
        }
        long started = System.currentTimeMillis();
        try {
            organisation(ownerEmail);
            as("owner", this::build);
            log.info("Demo data ready in {} s: {} ({} assets). Sign in as owner{} with password {}", (System.currentTimeMillis() - started) / 1000,
                    ORGANISATION, created.size(), DOMAIN, PASSWORD);
        } catch (RuntimeException e) {
            if (e instanceof com.pointregister.exception.ApiError api) {
                log.error("Demo data failed: {} {} {}", api.getDetails(), api.getMessage(), api.getData());
            }
            log.error("Demo data failed part way; drop the demo database (docs/DEMO-DATA.md), create it again and start again", e);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // ---- the organisation and its people

    private void organisation(String ownerEmail) {
        SystemContext.run(() -> tx.execute(s -> {
            AppUser user = auth.createPasswordUser(ownerEmail, "Ama Owusu", PASSWORD, true);
            Membership owner = auth.startOrganisation(user, ORGANISATION, "GA");
            org = owner.getOrganisationId();
            branch.put("head", owner.getHomeBranchId());
            people.put("owner", new Person("owner", user.getId(), owner.getId(), owner.getRoleCode()));
            return null;
        }));
    }

    private void person(String key, String name, String role, String home, Membership.BranchScope scope, List<String> extra,
                        List<String> sectorCodes) {
        SystemContext.run(() -> tx.execute(s -> {
            com.pointregister.config.TenantSession.bind(cs.getEm(), org, null);
            AppUser user = auth.createPasswordUser(key + DOMAIN, name, PASSWORD, true);
            Membership m = members.addForDemo(org, user.getId(), role, branch.get(home), scope,
                    extra.stream().map(branch::get).toList(), sectorCodes);
            people.put(key, new Person(key, user.getId(), m.getId(), role));
            return null;
        }));
    }

    // ---- the data

    private void build() {
        sectors.enable(List.of("EDUCATION", "GENERAL_BUSINESS"));
        branches();
        locations();
        person("admin", "Kwame Asante", "ADMIN", "head", Membership.BranchScope.ALL, List.of(), List.of());
        person("manager", "Efua Mensah", "ASSET_MANAGER", "head", Membership.BranchScope.ALL, List.of(), List.of());
        person("finance", "Yaw Boateng", "FINANCE", "head", Membership.BranchScope.ALL, List.of(), List.of());
        person("auditor", "Akosua Darko", "AUDITOR", "head", Membership.BranchScope.ALL, List.of(), List.of());
        person("kumasi.officer", "Kofi Adjei", "FIELD_OFFICER", "kumasi", Membership.BranchScope.SELECTED, List.of(), List.of());
        person("teacher", "Abena Owusu-Ansah", "VIEWER", "kumasi", Membership.BranchScope.SELECTED, List.of(), List.of("EDUCATION"));
        person("tema.storekeeper", "Kojo Frimpong", "FIELD_OFFICER", "tema", Membership.BranchScope.SELECTED, List.of(), List.of());

        rules();
        register();
        custodyAndCondition();
        movements();
        exits();
        stocktakes();
    }

    private void branches() {
        branch.put("tema", branch(null, "Tema Depot", "TMA", Branch.Type.DEPOT, "GA", "Tema"));
        branch.put("kumasi", branch(null, "Kumasi Campus", "KSI", Branch.Type.CAMPUS, "AS", "Kumasi"));
        branch.put("kumasi.annex", branch("kumasi", "Kumasi Annex", "KSA", Branch.Type.CAMPUS, "AS", "Kumasi"));
        branch.put("takoradi", branch(null, "Takoradi Office", "TKD", Branch.Type.BRANCH, "WP", "Takoradi"));
    }

    private UUID branch(String parent, String name, String code, Branch.Type type, String region, String city) {
        BranchDTO dto = new BranchDTO();
        dto.setParentId(parent == null ? branch.get("head") : branch.get(parent));
        dto.setName(name);
        dto.setCode(code);
        dto.setType(type);
        dto.setRegionCode(region);
        dto.setCity(city);
        return branches.create(dto).getId();
    }

    private void locations() {
        UUID head = place("head", null, Location.Type.SITE, "Ridge Head Office", "HQ");
        UUID admin = place("head", head, Location.Type.BUILDING, "Administration Block", "HQ-ADM");
        room.put("hq.finance", place("head", admin, Location.Type.ROOM, "Finance Office", "HQ-101"));
        room.put("hq.ict", place("head", admin, Location.Type.ROOM, "ICT Room", "HQ-102"));
        room.put("hq.boardroom", place("head", admin, Location.Type.ROOM, "Boardroom", "HQ-201"));
        room.put("hq.store", place("head", admin, Location.Type.ROOM, "Store Room", "HQ-B01"));

        UUID tema = place("tema", null, Location.Type.SITE, "Tema Industrial Yard", "TMA");
        UUID warehouse = place("tema", tema, Location.Type.BUILDING, "Warehouse 1", "TMA-W1");
        room.put("tema.bayA", place("tema", warehouse, Location.Type.ROOM, "Bay A", "TMA-A"));
        room.put("tema.bayB", place("tema", warehouse, Location.Type.ROOM, "Bay B", "TMA-B"));
        room.put("tema.workshop", place("tema", warehouse, Location.Type.ROOM, "Workshop", "TMA-WS"));

        UUID campus = place("kumasi", null, Location.Type.SITE, "Kumasi Main Campus", "KSI");
        UUID science = place("kumasi", campus, Location.Type.BUILDING, "Science Block", "KSI-SCI");
        room.put("ksi.lab1", place("kumasi", science, Location.Type.ROOM, "Chemistry Lab", "KSI-L1"));
        room.put("ksi.lab2", place("kumasi", science, Location.Type.ROOM, "Computer Lab", "KSI-L2"));
        UUID classes = place("kumasi", campus, Location.Type.BUILDING, "Classroom Block", "KSI-CLS");
        room.put("ksi.class3", place("kumasi", classes, Location.Type.ROOM, "Classroom 3", "KSI-C3"));
        room.put("ksi.library", place("kumasi", classes, Location.Type.ROOM, "Library", "KSI-LIB"));

        UUID annex = place("kumasi.annex", null, Location.Type.SITE, "Annex Grounds", "KSA");
        UUID hostel = place("kumasi.annex", annex, Location.Type.BUILDING, "Hostel", "KSA-H");
        room.put("ksa.dorm", place("kumasi.annex", hostel, Location.Type.ROOM, "Dormitory 1", "KSA-D1"));
        room.put("ksa.kitchen", place("kumasi.annex", hostel, Location.Type.ROOM, "Kitchen", "KSA-K"));

        UUID tkd = place("takoradi", null, Location.Type.SITE, "Harbour Road Office", "TKD");
        UUID office = place("takoradi", tkd, Location.Type.BUILDING, "Office Building", "TKD-OB");
        room.put("tkd.front", place("takoradi", office, Location.Type.ROOM, "Front Office", "TKD-F"));
        room.put("tkd.manager", place("takoradi", office, Location.Type.ROOM, "Manager's Office", "TKD-M"));
    }

    private UUID place(String branchKey, UUID parent, Location.Type type, String name, String code) {
        LocationDTO dto = new LocationDTO();
        dto.setBranchId(branch.get(branchKey));
        dto.setParentId(parent);
        dto.setType(type);
        dto.setName(name);
        dto.setCode(code);
        return locations.create(dto).getId();
    }

    private void rules() {
        // exits worth GHS 5,000 or more need Finance; movements between branches worth 20,000 or more need an Admin
        approvals.create(new ApprovalService.NewRule(ApprovalRule.Subject.EXIT, null, new BigDecimal("5000"), 1, "FINANCE",
                "Finance signs off disposals of GHS 5,000 or more"));
        approvals.create(new ApprovalService.NewRule(ApprovalRule.Subject.MOVEMENT, "BRANCH_TO_BRANCH", new BigDecimal("20000"), 1,
                "ADMIN", "An Admin approves high-value transfers"));
        // a photo of every damage report, a document for every exit
        evidence.create(new EvidenceService.NewRule(null, null, "DAMAGE_REPORTED", Media.Kind.PHOTO, 1, "Photo of the damage"));
        evidence.create(new EvidenceService.NewRule(null, null, "REGISTERED", Media.Kind.PHOTO, 1, "Photo of every new asset"));
    }

    // ---- the register

    /** What to register: sector, the template category's code, a name, how many, where, cost and age. */
    private record Batch(String sector, String categoryCode, String name, int count, String branchKey, String roomKey,
                         String cost, int ageMonths, Integer lifeMonths, Asset.Status status) {
    }

    private void register() {
        List<Batch> batches = List.of(
                new Batch("GENERAL_BUSINESS", "COMPUTERS", "Dell Latitude laptop", 6, "head", "hq.ict", "7800", 30, 48, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "FURNITURE", "Executive desk", 4, "head", "hq.finance", "2400", 70, 120, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "FURNITURE", "Boardroom chair", 8, "head", "hq.boardroom", "650", 20, 96, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "VEHICLES", "Toyota Hilux pickup", 2, "tema", "tema.bayA", "285000", 40, 96, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "GENERATORS", "Diesel generator 60 kVA", 1, "tema", "tema.workshop", "96000", 64, 120, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "PRINTERS", "HP LaserJet printer", 3, "tema", "tema.bayB", "4200", 50, 60, Asset.Status.IN_STORE),
                new Batch("EDUCATION", "STUDENT_FURNITURE", "Student desk", 10, "kumasi", "ksi.class3", "420", 26, 120, Asset.Status.IN_USE),
                new Batch("EDUCATION", "LABORATORY", "Microscope", 5, "kumasi", "ksi.lab1", "3600", 55, 120, Asset.Status.IN_USE),
                new Batch("EDUCATION", "COMPUTERS", "Lab desktop computer", 6, "kumasi", "ksi.lab2", "5200", 62, 60, Asset.Status.IN_USE),
                new Batch("EDUCATION", "LIBRARY_FURNITURE", "Library bookshelf", 3, "kumasi", "ksi.library", "1500", 90, 180, Asset.Status.IN_USE),
                new Batch("EDUCATION", "STUDENT_FURNITURE", "Bunk bed", 6, "kumasi.annex", "ksa.dorm", "1100", 35, 120, Asset.Status.IN_USE),
                new Batch("EDUCATION", "KITCHEN", "Industrial cooker", 1, "kumasi.annex", "ksa.kitchen", "18500", 80, 96, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "FURNITURE", "Reception desk", 1, "takoradi", "tkd.front", "3100", 15, 120, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "COMPUTERS", "Office laptop", 2, "takoradi", "tkd.manager", "6900", 8, 48, Asset.Status.IN_USE),
                new Batch("GENERAL_BUSINESS", "OFFICE_EQUIPMENT", "Split air conditioner", 3, "takoradi", "tkd.front", "5400", 44, 84, Asset.Status.IN_USE));
        Map<String, List<CategoryService.CategoryView>> leaves = new HashMap<>();
        for (String sector : List.of("EDUCATION", "GENERAL_BUSINESS")) leaves.put(sector, leaves(categories.tree(sector)));
        Set<UUID> lifeSet = new HashSet<>();
        int serial = 1;
        for (Batch b : batches) {
            CategoryService.CategoryView category = pick(leaves.get(b.sector()), b.sector(), b.categoryCode());
            if (b.lifeMonths() != null && lifeSet.add(category.id())) {
                categoryAdmin.updateCategory(category.id(), new CategoryAdminService.CategoryChange(category.version(), null, null, null,
                        b.lifeMonths(), null));
            }
            ObjectNode attributes = attributes(b.sector(), category.id(), serial);
            for (int i = 1; i <= b.count(); i++) {
                LocalDate acquired = AppTime.today().minusMonths(b.ageMonths()).minusDays(i * 3L);
                BigDecimal cost = new BigDecimal(b.cost()).add(BigDecimal.valueOf((i % 3) * 25L));
                Asset.Condition cond = b.ageMonths() > 60 ? Asset.Condition.FAIR : b.ageMonths() > 24 ? Asset.Condition.GOOD : Asset.Condition.NEW;
                AssetService.AssetView a = assets.create(new AssetService.NewAsset(category.id(), branch.get(b.branchKey()),
                        room.get(b.roomKey()), null, null, null, b.name() + " " + i, "Demo asset", b.status(), cond, cond, acquired, cost,
                        "GHS", i % 2 == 0 ? "Melcom Ltd" : "CompuGhana", "INV-" + (24000 + serial), acquired.plusDays(14), null,
                        attributes));
                // a photo of most new assets, so the evidence rule is met for them (and not for a few)
                if (serial % 7 != 0) assets.attachMedia(a.id(), firstEvent(a.id()), photo("Asset " + a.code()), true);
                created.add(a);
                serial++;
            }
        }
    }

    private static List<CategoryService.CategoryView> leaves(List<CategoryService.CategoryView> tree) {
        List<CategoryService.CategoryView> out = new ArrayList<>();
        for (CategoryService.CategoryView c : tree) {
            if (c.hidden()) continue;
            if (c.children() == null || c.children().isEmpty()) out.add(c);
            else out.addAll(leaves(c.children()));
        }
        return out;
    }

    /** The sector template's leaf category with this code; the demo stops when the template has none. */
    private static CategoryService.CategoryView pick(List<CategoryService.CategoryView> leaves, String sector, String code) {
        return leaves.stream().filter(c -> c.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalStateException("The " + sector + " template has no category " + code));
    }

    /** Values for the category's required fields (and a serial number when it has one). */
    private ObjectNode attributes(String sector, UUID categoryId, int serial) {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        for (CategoryService.FieldView f : categories.fields(sector, categoryId)) {
            if (f.hidden()) continue;
            boolean serialField = f.key().contains("serial");
            if (!f.required() && !serialField) continue;
            JsonNode options = f.options();
            switch (f.type()) {
                case TEXT, LONG_TEXT -> out.put(f.key(), fit(serialField ? "SN-" + (100000 + serial)
                        : f.key().contains("registration") ? "GR " + (1000 + serial) + "-24" : "Demo " + f.label(), f.validation()));
                case INTEGER -> out.put(f.key(), number(f.validation(), 1));
                case DECIMAL -> out.put(f.key(), number(f.validation(), 1));
                case BOOLEAN -> out.put(f.key(), true);
                case DATE -> out.put(f.key(), AppTime.today().minusYears(1).toString());
                case SELECT -> {
                    if (options != null && !options.isEmpty()) out.put(f.key(), options.get(0).asString());
                }
                case MULTI_SELECT -> {
                    if (options != null && !options.isEmpty()) out.putArray(f.key()).add(options.get(0).asString());
                }
            }
        }
        return out;
    }

    /** The text cut to the field's maxLength, if it has one. */
    private static String fit(String text, JsonNode validation) {
        if (validation != null && validation.has("maxLength")) {
            int max = validation.get("maxLength").asInt();
            if (max > 0 && text.length() > max) return text.substring(0, max);
        }
        return text;
    }

    private static long number(JsonNode validation, long fallback) {
        if (validation != null && validation.has("min")) return Math.max(fallback, validation.get("min").asLong());
        return fallback;
    }

    private UUID firstEvent(UUID assetId) {
        return assets.events(assetId).getFirst().id();
    }

    // ---- custody, moves, condition and damage

    private void custodyAndCondition() {
        AssetService.AssetView laptop1 = named("Dell Latitude laptop 1");
        AssetService.AssetView laptop2 = named("Dell Latitude laptop 2");
        AssetService.AssetView laptop3 = named("Dell Latitude laptop 3");
        AssetService.AssetView labPc = named("Lab desktop computer 1");
        // assignments: two acknowledged, one not yet
        custody.assign(laptop1.id(), new CustodyService.HandOut(version(laptop1.id()), people.get("manager").membershipId(), null,
                Asset.Condition.GOOD, "Issued for field audits", photo("Signature")));
        custody.assign(laptop2.id(), new CustodyService.HandOut(version(laptop2.id()), people.get("finance").membershipId(), null,
                null, null, null));
        custody.assign(labPc.id(), new CustodyService.HandOut(version(labPc.id()), people.get("kumasi.officer").membershipId(), null,
                null, "Lab technician's workstation", null));
        as("manager", () -> custody.acknowledge(custodyId(laptop1.id())));
        as("kumasi.officer", () -> custody.acknowledge(custodyId(labPc.id())));
        // check-outs: one due soon, one next month
        custody.checkout(laptop3.id(), new CustodyService.HandOut(version(laptop3.id()), people.get("auditor").membershipId(),
                AppTime.now().plusDays(2), null, "Year-end audit visit to Tema", null));
        AssetService.AssetView printer = named("HP LaserJet printer 1");
        custody.checkout(printer.id(), new CustodyService.HandOut(version(printer.id()), people.get("tema.storekeeper").membershipId(),
                AppTime.now().plusDays(30), null, "Loan to the Tema site office", null));
        // a returned assignment, so the history shows a full round
        AssetService.AssetView laptop4 = named("Dell Latitude laptop 4");
        custody.assign(laptop4.id(), new CustodyService.HandOut(version(laptop4.id()), people.get("admin").membershipId(), null, null, null, null));
        custody.returnAsset(laptop4.id(), new CustodyService.TakeBack(version(laptop4.id()), Asset.Condition.GOOD, Asset.Status.IN_STORE,
                "Replaced by a new model", null));

        // moves within a branch
        AssetService.AssetView chair = named("Boardroom chair 8");
        condition.move(chair.id(), new ConditionService.Move(version(chair.id()), room.get("hq.finance"), "Extra seat for Finance"));
        AssetService.AssetView desk = named("Student desk 10");
        condition.move(desk.id(), new ConditionService.Move(version(desk.id()), room.get("ksi.library"), "Reading corner"));

        // condition changes
        AssetService.AssetView ac = named("Split air conditioner 3");
        condition.changeCondition(ac.id(), new ConditionService.ConditionChange(version(ac.id()), Asset.Condition.POOR,
                Asset.Status.UNDER_REPAIR, "Not cooling; technician called"));
        AssetService.AssetView shelf = named("Library bookshelf 3");
        condition.changeCondition(shelf.id(), new ConditionService.ConditionChange(version(shelf.id()), Asset.Condition.POOR, null,
                "Worn finish"));

        // damage: one open, one resolved, one major with the asset under repair
        AssetService.AssetView microscope = named("Microscope 2");
        as("kumasi.officer", () -> condition.reportDamage(microscope.id(), new ConditionService.NewDamage(version(microscope.id()), null,
                DamageReport.Cause.ACCIDENT, DamageReport.Severity.MODERATE, "Eyepiece cracked after a fall", new BigDecimal("450"),
                null, people.get("kumasi.officer").membershipId(), null, null, null, null, List.of(photo("Cracked eyepiece")), null)));
        AssetService.AssetView bunk = named("Bunk bed 4");
        ConditionService.DamageView fixed = condition.reportDamage(bunk.id(), new ConditionService.NewDamage(version(bunk.id()),
                AppTime.today().minusDays(20), DamageReport.Cause.WEAR, DamageReport.Severity.MINOR, "Loose ladder rung", null, null,
                null, "Hostel prefect", null, null, null, List.of(photo("Loose rung")), null));
        condition.resolve(fixed.id(), new ConditionService.Resolve(fixed.version(), DamageReport.Resolution.REPAIRED,
                "Welded by the maintenance team", Asset.Condition.GOOD, null));
        AssetService.AssetView pickup = named("Toyota Hilux pickup 2");
        condition.reportDamage(pickup.id(), new ConditionService.NewDamage(version(pickup.id()), AppTime.today().minusDays(3),
                DamageReport.Cause.ACCIDENT, DamageReport.Severity.MAJOR, "Rear bumper and tail lights damaged in a yard collision",
                new BigDecimal("12500"), "GHS", null, "Contract driver", "SIC-MTR-2026-0193", null, Asset.Status.UNDER_REPAIR,
                List.of(photo("Bumper damage"), photo("Tail lights")), null));
    }

    // ---- movements

    private void movements() {
        UUID repairer = thirdParties.create(new ThirdPartyService.ThirdPartyInput("Accra Generator Services", ThirdParty.Type.VENDOR_REPAIRER,
                "Samuel Tetteh", "+233244000111", "service@agsl.test", "GA-145-7721", "Authorised Perkins dealer", null)).id();
        thirdParties.create(new ThirdPartyService.ThirdPartyInput("Ghana Standards Authority", ThirdParty.Type.GOVERNMENT_AGENCY,
                "Calibration desk", "+233302500065", null, null, "Calibration of lab instruments", null));
        thirdParties.create(new ThirdPartyService.ThirdPartyInput("Coastal Equipment Leasing", ThirdParty.Type.LESSOR,
                "Mavis Quaye", "+233208123456", "leasing@coastal.test", null, "Leases the Takoradi photocopier", null));

        // 1. a completed transfer: three chairs from the head office to Tema, received in full
        List<UUID> chairs = List.of(named("Boardroom chair 1").id(), named("Boardroom chair 2").id(), named("Boardroom chair 3").id());
        MovementService.MovementView done = movements.create(new MovementService.NewMovement(Movement.Type.BRANCH_TO_BRANCH,
                branch.get("head"), branch.get("tema"), room.get("tema.bayB"), null, null, "TR-0001", "Furnishing the Tema office",
                AppTime.today().plusDays(2), null, null, null, null, chairs));
        done = dispatch(done, "Kofi Transport", "GR 2231-24", "WB-55102");
        UUID doneId = done.movement().id();
        long doneVersion = done.movement().version();
        as("tema.storekeeper", () -> movements.receive(doneId, new MovementService.Receipt(doneVersion,
                chairs.stream().map(a -> new MovementService.ScannedItem(a, null, null, null)).toList(), null, null, null)));

        // 2. in transit: two microscopes from Kumasi to the Annex
        List<UUID> scopes = List.of(named("Microscope 4").id(), named("Microscope 5").id());
        MovementService.MovementView transit = movements.create(new MovementService.NewMovement(Movement.Type.BRANCH_TO_BRANCH,
                branch.get("kumasi"), branch.get("kumasi.annex"), null, null, null, null, "Science club at the Annex",
                AppTime.today().plusDays(1), null, null, null, null, scopes));
        dispatch(transit, "School bus", "AS 4410-19", null);

        // 3. with a third party: the generator at the repairer
        UUID generator = named("Diesel generator 60 kVA 1").id();
        MovementService.MovementView repair = movements.create(new MovementService.NewMovement(Movement.Type.THIRD_PARTY,
                branch.get("tema"), null, null, repairer, Movement.Purpose.REPAIR, "JOB-7781", "Overhaul after 10,000 hours",
                AppTime.today().plusDays(14), new BigDecimal("8500"), null, null, null, List.of(generator)));
        dispatch(repair, "Repairer's low-loader", "GT 9081-22", "WB-55133");

        // 4. waiting for approval: a pickup (over the 20,000 rule) requested by the asset manager
        UUID pickup1 = named("Toyota Hilux pickup 1").id();
        as("manager", () -> movements.create(new MovementService.NewMovement(Movement.Type.BRANCH_TO_BRANCH, branch.get("tema"),
                branch.get("takoradi"), null, null, null, null, "Pickup for the Takoradi sales team", AppTime.today().plusDays(5),
                null, null, null, null, List.of(pickup1))));
    }

    private MovementService.MovementView dispatch(MovementService.MovementView m, String carrier, String vehicle, String waybill) {
        List<MovementService.ScannedItem> items = m.items().stream()
                .map(i -> new MovementService.ScannedItem(i.assetId(), null, null, null)).toList();
        return movements.dispatch(m.movement().id(), new MovementService.Dispatch(m.movement().version(), items, null, carrier, vehicle,
                waybill, null, null, null));
    }

    // ---- exits

    private void exits() {
        // completed at once (under the GHS 5,000 rule): a scrapped chair
        AssetService.AssetView chair = named("Boardroom chair 7");
        as("manager", () -> exits.request(new ExitService.NewExit(chair.id(), version(chair.id()), AssetExit.Type.SCRAPPED,
                "Frame broken beyond repair", null, new BigDecimal("40"), "GHS", "Kpone Scrap Dealers", "RCPT-3312",
                List.of(photo("Broken frame")))));
        // waiting for Finance: an old lab computer to be sold
        AssetService.AssetView pc = named("Lab desktop computer 6");
        as("manager", () -> exits.request(new ExitService.NewExit(pc.id(), version(pc.id()), AssetExit.Type.SOLD,
                "Replaced by the new lab; sold to a staff member", null, new BigDecimal("900"), "GHS", "Yaw Ofori", null,
                List.of(photo("Sale agreement")))));
        // approved by Finance: a laptop donated to a partner school
        AssetService.AssetView laptop = named("Dell Latitude laptop 6");
        ExitService.ExitView donated = as("manager", () -> exits.request(new ExitService.NewExit(laptop.id(), version(laptop.id()),
                AssetExit.Type.DONATED, "Donated to Nima Community School", null, null, null, "Nima Community School", "DON-2026-04",
                List.of(photo("Donation letter")))));
        as("finance", () -> exits.decide(donated.id(), new ExitService.Decision(true, "Approved; donation letter on file")));
        // lost: a missing printer written off (marked missing by the stock-take below first? no: by hand here)
        AssetService.AssetView printer = named("HP LaserJet printer 3");
        condition.changeCondition(printer.id(), new ConditionService.ConditionChange(version(printer.id()), null, Asset.Status.MISSING,
                "Not found since the office move"));
        exits.request(new ExitService.NewExit(printer.id(), version(printer.id()), AssetExit.Type.LOST, "Not found after a search of both bays",
                null, null, null, null, "POLICE-TMA-118", List.of(photo("Police extract"))));
    }

    // ---- stock-takes

    private void stocktakes() {
        // closed: the Takoradi office counted, one wrong room, one missing that turned up, all reconciled
        StocktakeService.StocktakeView t = stocktakes.create(new StocktakeService.NewStocktake("Takoradi year-end count",
                branch.get("takoradi"), List.of(), "Counted by the office manager"));
        t = stocktakes.start(t.id(), new StocktakeService.Step(t.version()));
        List<StocktakeService.ScanIn> scans = new ArrayList<>();
        int n = 0;
        for (AssetService.AssetView a : created) {
            if (!a.branchId().equals(branch.get("takoradi")) || a.name().equals("Split air conditioner 2")) continue;
            UUID where = a.name().equals("Office laptop 2") ? room.get("tkd.front") : a.locationId();
            scans.add(new StocktakeService.ScanIn("tkd-" + (++n), StocktakeScan.Method.SCAN, a.code(), null, where, null));
        }
        stocktakes.scan(t.id(), new StocktakeService.ScanBatch(scans));
        t = stocktakes.get(t.id());
        t = stocktakes.finishCount(t.id(), new StocktakeService.Step(t.version()));
        List<StocktakeService.Resolution> resolutions = new ArrayList<>();
        for (StocktakeService.LineView l : stocktakes.lines(t.id(), PageRequest.of(0, 200), null, true).pageResult()) {
            StocktakeLine.Resolution r = switch (l.result()) {
                case WRONG_LOCATION -> StocktakeLine.Resolution.RELOCATE;
                case MISSING -> StocktakeLine.Resolution.IGNORE;
                default -> StocktakeLine.Resolution.IGNORE;
            };
            resolutions.add(new StocktakeService.Resolution(l.id(), r, r == StocktakeLine.Resolution.IGNORE
                    ? "Away for repair at the time of the count" : null));
        }
        if (!resolutions.isEmpty()) stocktakes.reconcile(t.id(), new StocktakeService.Resolutions(resolutions));
        t = stocktakes.get(t.id());
        stocktakes.close(t.id(), new StocktakeService.Step(t.version()));

        // open: the Annex is being counted now (its assets are held), part scanned, one unknown code
        StocktakeService.StocktakeView open = stocktakes.create(new StocktakeService.NewStocktake("Annex term-end count",
                branch.get("kumasi.annex"), List.of(), null));
        open = stocktakes.start(open.id(), new StocktakeService.Step(open.version()));
        List<StocktakeService.ScanIn> some = new ArrayList<>();
        int k = 0;
        for (AssetService.AssetView a : created) {
            if (!a.branchId().equals(branch.get("kumasi.annex")) || ++k > 3) continue;
            some.add(new StocktakeService.ScanIn("ksa-" + k, StocktakeScan.Method.SCAN, a.code(), null, a.locationId(), null));
        }
        some.add(new StocktakeService.ScanIn("ksa-x", StocktakeScan.Method.SCAN, "OLD-TAG-0091", null, null, null));
        stocktakes.scan(open.id(), new StocktakeService.ScanBatch(some));

        // a draft for Tema, not started
        stocktakes.create(new StocktakeService.NewStocktake("Tema quarterly count", branch.get("tema"), List.of(room.get("tema.bayA"),
                room.get("tema.bayB")), "Bays only; the workshop is counted separately"));
    }

    // ---- helpers

    private AssetService.AssetView named(String name) {
        return created.stream().filter(a -> a.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("No demo asset named " + name));
    }

    private long version(UUID assetId) {
        return assets.get(assetId).version();
    }

    private UUID custodyId(UUID assetId) {
        return custody.history(assetId).getFirst().id();
    }

    /** A small PNG, uploaded and confirmed as the app's upload flow would, unattached; returns its media id. */
    private UUID photo(String caption) {
        byte[] png = png(caption);
        var ticket = media.ticket(Media.Kind.PHOTO, "image/png", png.length);
        storage.put(ObjectStorage.Bucket.PRIVATE, ticket.key(), png, "image/png");
        return media.confirm(Media.Kind.PHOTO, ticket.key(), "demo-" + (++imageNo) + ".png", caption, null).id();
    }

    private static byte[] png(String text) {
        BufferedImage image = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(0xE8EEF4));
        g.fillRect(0, 0, 320, 200);
        g.setColor(new Color(0x1F3A5F));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        g.drawString(text, 16, 104);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        g.drawString("Point Register demo data", 16, 180);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runs {@code work} signed in as the demo member, as a request with their access token would be. */
    private void as(String key, Runnable work) {
        as(key, () -> {
            work.run();
            return null;
        });
    }

    private <T> T as(String key, Supplier<T> work) {
        var previous = SecurityContextHolder.getContext().getAuthentication();
        Person p = people.get(key);
        Instant now = Instant.now();
        RequestContext ctx = new RequestContext(p.userId(), org, p.membershipId(), p.role(), List.of("pwd"), now, false, now, null);
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + p.role()));
        permissions.permissionsOf(p.role()).forEach(x -> authorities.add(new SimpleGrantedAuthority(x)));
        UsernamePasswordAuthenticationToken token = new UsernamePasswordAuthenticationToken(p.userId().toString(), null, authorities);
        token.setDetails(ctx);
        SecurityContextHolder.getContext().setAuthentication(token);
        try {
            return work.get();
        } finally {
            SecurityContextHolder.getContext().setAuthentication(previous);
        }
    }
}
