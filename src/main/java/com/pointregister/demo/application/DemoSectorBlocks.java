package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.application.AssetService;
import com.pointregister.biological.application.BiologicalService;
import com.pointregister.biological.domain.BioGroup;
import com.pointregister.biological.domain.BioMovement;
import com.pointregister.booking.application.BookingService;
import com.pointregister.geo.application.GeoService;
import com.pointregister.geo.domain.MapFeature;
import com.pointregister.inspection.application.InspectionService;
import com.pointregister.site.application.SiteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * The Phase 9 shared building blocks, each added once: the map (assets placed around their branch's town, land
 * parcels, a mast, a yard and the head office site), inspection checklists, bookings, assets at customer sites and biological
 * assets.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoSectorBlocks {
    private static final Logger log = LoggerFactory.getLogger(DemoSectorBlocks.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Where each demo branch is: its town (latitude, longitude). */
    static final Map<String, double[]> TOWNS = Map.of(
            "head", new double[]{5.5600, -0.1969},
            "tema", new double[]{5.6698, -0.0166},
            "kumasi", new double[]{6.6885, -1.6244},
            "kumasi.annex", new double[]{6.6730, -1.5650},
            "takoradi", new double[]{4.8976, -1.7603});
    static final double[] ACCRA = {5.6037, -0.1870};

    private final DemoOrganisations orgs;
    private final GeoService geo;
    private final InspectionService inspections;
    private final BookingService bookings;
    private final AssetLedger ledger;
    private final SiteService sites;
    private final BiologicalService bio;
    private final TransactionTemplate readTx;

    DemoSectorBlocks(DemoOrganisations orgs, GeoService geo, InspectionService inspections, BookingService bookings, AssetLedger ledger,
                     SiteService sites, BiologicalService bio, PlatformTransactionManager transactions) {
        this.orgs = orgs;
        this.geo = geo;
        this.inspections = inspections;
        this.bookings = bookings;
        this.ledger = ledger;
        this.sites = sites;
        this.bio = bio;
        this.readTx = new TransactionTemplate(transactions);
        this.readTx.setReadOnly(true);
    }

    void ridgeview(DemoContext d) {
        map(d);
        inspections(d);
        bookings(d);
        sites(d);
        biological(d);
    }

    // ---- biological assets

    /**
     * The school farm at the Kumasi annex: two laying flocks, a goat herd and a tilapia pond, each opened three months
     * ago with its value; births, purchases, deaths, sales and a transfer between the flocks since; a flock count that
     * found fewer birds; and this month's valuations at market prices less costs to sell.
     */
    void biological(DemoContext d) {
        if (orgs.has(d, "bio_group")) return;
        UUID branch = d.branch.getOrDefault("kumasi.annex", d.branch.get("head"));
        if (branch == null) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " biological assets");
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Africa/Accra"));
        java.time.LocalDate opened = today.minusDays(90);
        Map<String, UUID> group = new HashMap<>();
        d.as("manager", () -> {
            Object[][] groups = {
                    {"FLOCK-A", "Layer flock A", BioGroup.Kind.POULTRY, "Isa Brown layers", "bird", "1200", "90000.00"},
                    {"FLOCK-B", "Layer flock B", BioGroup.Kind.POULTRY, "Isa Brown layers", "bird", "400", "30000.00"},
                    {"GOATS", "Goat herd", BioGroup.Kind.LIVESTOCK, "West African Dwarf goats", "head", "45", "40500.00"},
                    {"POND-2", "Tilapia pond 2", BioGroup.Kind.FISH, "Nile tilapia", "kg", "850", "21250.00"}};
            for (Object[] g : groups) {
                c.run("group", () -> group.put((String) g[0], bio.createGroup(new BiologicalService.GroupIn(null, (String) g[0], (String) g[1],
                        (BioGroup.Kind) g[2], (String) g[3], (String) g[4], branch, null, null, opened, new BigDecimal((String) g[5]),
                        new BigDecimal((String) g[6]), "School farm", null, null)).id()));
            }
            if (group.size() < 4) return;
            move(c, group.get("FLOCK-A"), BioMovement.Kind.DEATH, "35", today.minusDays(60), null, null, "Heat stress");
            move(c, group.get("FLOCK-A"), BioMovement.Kind.SALE, "100", today.minusDays(40), "70.00", "Kejetia market traders", "Spent hens");
            move(c, group.get("FLOCK-B"), BioMovement.Kind.PURCHASE, "200", today.minusDays(30), "80.00", "Akate Farms", "Point-of-lay pullets");
            c.run("transfer", () -> bio.move(group.get("FLOCK-A"), new BiologicalService.MoveIn(BioMovement.Kind.TRANSFER_OUT, new BigDecimal("50"),
                    today.minusDays(20), null, null, null, "Moved to the new pen", group.get("FLOCK-B"))));
            move(c, group.get("GOATS"), BioMovement.Kind.BIRTH, "9", today.minusDays(50), null, null, "Kidding season");
            move(c, group.get("GOATS"), BioMovement.Kind.SALE, "4", today.minusDays(15), "950.00", "Aboabo livestock market", null);
            move(c, group.get("POND-2"), BioMovement.Kind.HARVEST, "300", today.minusDays(10), "28.00", "Fish traders", "Partial harvest");
            c.run("count", () -> bio.count(group.get("FLOCK-A"), new BiologicalService.CountIn(today.minusDays(2), new BigDecimal("1004"),
                    "Monthly flock count")));
            c.run("valuation", () -> bio.value(group.get("FLOCK-A"), new BiologicalService.ValueIn(today, new BigDecimal("85.00"), new BigDecimal("5.00"),
                    "Kejetia market prices", null)));
            c.run("valuation", () -> bio.value(group.get("FLOCK-B"), new BiologicalService.ValueIn(today, new BigDecimal("85.00"), new BigDecimal("5.00"),
                    "Kejetia market prices", null)));
            c.run("valuation", () -> bio.value(group.get("GOATS"), new BiologicalService.ValueIn(today, new BigDecimal("1000.00"), new BigDecimal("8.00"),
                    "Aboabo market prices", null)));
            c.run("valuation", () -> bio.value(group.get("POND-2"), new BiologicalService.ValueIn(today, new BigDecimal("27.00"), new BigDecimal("3.00"),
                    "Fish traders' price", null)));
        });
        c.report();
    }

    private void move(DemoVolume.Counter c, UUID group, BioMovement.Kind kind, String quantity, java.time.LocalDate on, String price, String counterparty,
                      String reason) {
        c.run("movement", () -> bio.move(group, new BiologicalService.MoveIn(kind, new BigDecimal(quantity), on, price == null ? null : new BigDecimal(price),
                null, counterparty, reason, null)));
    }

    // ---- assets at customer sites

    /**
     * Three customer outlets in Kumasi and Accra with assets placed there (a deposit and an agreement each), an audit of
     * the first with one asset not found, a recovery asked for at the second (the outlet closing), and one asset back.
     */
    void sites(DemoContext d) {
        if (orgs.has(d, "customer_site")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " sites");
        d.as("manager", () -> {
            List<AssetService.AssetView> free = d.live(d.created.subList(Math.min(d.created.size(), 80), d.created.size()), DemoContext::free, 60)
                    .stream().filter(a -> unheld(a.id(), AssetHold.Purpose.MOVE)).limit(7).toList();
            if (free.size() < 7 || !d.branch.containsKey("kumasi")) return;
            List<SiteService.SiteView> made = new ArrayList<>();
            Object[][] outlets = {
                    {"KSI-OUT-014", "Adum Cold Store", "kumasi", "Mrs Afia Serwaa", "+233244100014", 6.6922, -1.6240},
                    {"KSI-OUT-027", "Kejetia Mini Mart", "kumasi", "Mr Yaw Darko", "+233244100027", 6.6970, -1.6178},
                    {"ACC-OUT-003", "Osu Corner Shop", "head", "Ms Esi Quaye", "+233244100003", 5.5560, -0.1820}};
            for (Object[] o : outlets) {
                UUID branch = d.branch.get((String) o[2]);
                if (branch == null) continue;
                c.run("site", () -> made.add(sites.createSite(new SiteService.SiteIn(null, (String) o[0], (String) o[1], null, branch, null, null,
                        (String) o[3], (String) o[4], dec((double) o[5]), dec((double) o[6]), null, null, null, null, null, null))));
            }
            if (made.size() < 3) return;
            c.run("placement", () -> sites.place(made.get(0).id(), new SiteService.PlaceIn(List.of(free.get(0).id(), free.get(1).id(), free.get(2).id()),
                    "AGR-2026-014", new BigDecimal("500.00"))));
            c.run("placement", () -> sites.place(made.get(1).id(), new SiteService.PlaceIn(List.of(free.get(3).id(), free.get(4).id()), "AGR-2026-027",
                    new BigDecimal("500.00"))));
            c.run("placement", () -> sites.place(made.get(2).id(), new SiteService.PlaceIn(List.of(free.get(5).id(), free.get(6).id()), "AGR-2026-003",
                    null)));
            c.run("audit", () -> sites.audit(made.get(0).id(), new SiteService.AuditIn(List.of(
                    new SiteService.AuditLineIn(free.get(0).id(), true, null),
                    new SiteService.AuditLineIn(free.get(1).id(), true, "Door seal worn"),
                    new SiteService.AuditLineIn(free.get(2).id(), false, "Owner says it was taken for repair")), dec(6.6922), dec(-1.6240),
                    "Quarterly outlet audit", null)));
            c.run("recovery", () -> {
                for (SiteService.PlacementView p : sites.site(made.get(1).id()).placements()) {
                    sites.requestRecovery(p.id(), new SiteService.RecoveryRequest("The outlet is closing at the end of the month",
                            java.time.LocalDate.now().plusDays(14)));
                }
            });
            c.run("recovery", () -> {
                SiteService.PlacementView p = sites.site(made.get(2).id()).placements().getFirst();
                sites.recover(p.id(), new SiteService.Recover(SiteService.Outcome.RECOVERED, null, null, "Collected after the shop refit"));
            });
        });
        c.report();
    }

    // ---- bookings

    /**
     * Rentals of free assets: one returned last week with a damage charge, one out now, one confirmed for next week
     * (with a second request for the same days, left unconfirmed), and one cancelled.
     */
    void bookings(DemoContext d) {
        if (orgs.has(d, "booking")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " bookings");
        d.as("manager", () -> {
            // free assets nothing else holds (a movement, a count, an exit, a disposal)
            List<AssetService.AssetView> free = d.live(d.created.subList(Math.min(d.created.size(), 40), d.created.size()), DemoContext::free, 40)
                    .stream().filter(a -> unheld(a.id(), AssetHold.Purpose.MOVE)).limit(8).toList();
            if (free.size() < 8) return;
            java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).withMinute(0).withSecond(0).withNano(0);
            c.run("booking", () -> {
                BookingService.BookingView b = book(d, "Grace Mensah (wedding)", "+233244000111", free.subList(0, 2), now.minusDays(9), now.minusDays(7), true);
                b = bookings.checkOut(b.id(), new BookingService.CheckOut(b.version(), null));
                bookings.giveBack(b.id(), new BookingService.Return(b.version(), List.of(
                        new BookingService.ReturnItem(free.get(0).id(), new BigDecimal("150.00"), "Torn cover"),
                        new BookingService.ReturnItem(free.get(1).id(), null, null)), null, "Back a day late"));
            });
            c.run("booking", () -> {
                BookingService.BookingView b = book(d, "Kofi Boateng (funeral)", "+233244000222", free.subList(2, 4), now.minusDays(1), now.plusDays(2), true);
                bookings.checkOut(b.id(), new BookingService.CheckOut(b.version(), null));
            });
            c.run("booking", () -> book(d, "St Peter's youth camp", null, free.subList(4, 6), now.plusDays(6), now.plusDays(9), true));
            c.run("booking", () -> book(d, "Ama Owusu Events", "+233244000333", free.subList(5, 7), now.plusDays(7), now.plusDays(8), false));
            c.run("booking", () -> {
                BookingService.BookingView b = book(d, "Kwame Asante", null, free.subList(7, 8), now.plusDays(3), now.plusDays(4), false);
                bookings.cancel(b.id(), new BookingService.Cancel("Customer found another hall"));
            });
        });
        c.report();
    }

    private BookingService.BookingView book(DemoContext d, String customer, String phone, List<AssetService.AssetView> assets,
                                            java.time.OffsetDateTime start, java.time.OffsetDateTime end, boolean confirm) {
        return bookings.create(new BookingService.NewBooking(null, customer, phone, null, "Rental", null, start, end,
                assets.stream().map(a -> new BookingService.ItemIn(a.id(), new BigDecimal("80.00"))).toList(), new BigDecimal("200.00"), "GHS", null, confirm));
    }

    // ---- inspection checklists

    /**
     * Three checklists (a room check, a health-and-safety inspection that reports faults, a boundary walk of land),
     * room checks passed and failed, a failed safety inspection that raised a fault, and a boundary walk under way.
     */
    void inspections(DemoContext d) {
        if (orgs.has(d, "inspection_template")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " inspections");
        Map<String, UUID> template = new HashMap<>();
        d.as("manager", () -> {
            c.run("checklist", () -> template.put("room", inspections.createTemplate(new InspectionService.TemplateIn(null, "Room check", "ROOM", null, null,
                    List.of(item("clean", "Clean and tidy", "CHECK", true, false, null, null, false),
                            item("furniture", "Furniture", "CHOICE", true, false, List.of("Good", "Worn", "Broken"), List.of("Broken"), false),
                            item("lights", "All lights work", "PASS_FAIL", true, false, null, null, false),
                            item("room_photo", "Photo of the room", "PHOTO", true, false, null, null, false)), true, null)).id()));
            c.run("checklist", () -> template.put("hse", inspections.createTemplate(new InspectionService.TemplateIn(null, "Health and safety inspection",
                    "HSE", null, null,
                    List.of(item("extinguisher", "Fire extinguisher in date and charged", "PASS_FAIL", true, true, null, null, true),
                            item("pressure", "Extinguisher pressure (bar)", "NUMBER", true, false, null, null, true),
                            item("exits", "Exits clear", "PASS_FAIL", true, false, null, null, false),
                            item("remarks", "Remarks", "TEXT", false, false, null, null, false)), true, null)).id()));
            c.run("checklist", () -> template.put("boundary", inspections.createTemplate(new InspectionService.TemplateIn(null, "Boundary walk", "ENCROACHMENT",
                    null, null,
                    List.of(item("pillars", "Boundary pillars in place", "PASS_FAIL", true, true, null, null, false),
                            item("encroachment", "Signs of encroachment", "CHOICE", true, false, List.of("None", "Suspected", "Building started"),
                                    List.of("Building started"), false),
                            item("notes", "What was seen", "TEXT", false, false, null, null, false)), true, null)).id()));
        });
        List<AssetService.AssetView> pool = d.created.subList(0, Math.min(d.created.size(), 12));
        d.as("manager", () -> {
            for (int k = 0; k < pool.size() && template.containsKey("room"); k++) {
                AssetService.AssetView a = pool.get(k);
                boolean bad = k % 4 == 3;
                c.run("inspection", () -> {
                    InspectionService.InspectionView v = inspections.start(new InspectionService.StartIn(template.get("room"), a.id(), null, null, null, null));
                    v = inspections.answer(v.id(), new InspectionService.Answers(List.of(
                            new InspectionService.AnswerIn("clean", "true", null, null),
                            new InspectionService.AnswerIn("furniture", bad ? "Broken" : "Good", bad ? "Chair leg snapped" : null, null),
                            new InspectionService.AnswerIn("lights", "PASS", null, null),
                            new InspectionService.AnswerIn("room_photo", null, null, List.of(d.photo("Room check " + a.name()))))));
                    inspections.complete(v.id(), new InspectionService.Complete(v.version(), null, null, null));
                });
            }
            if (!pool.isEmpty() && template.containsKey("hse")) {
                AssetService.AssetView a = pool.getFirst();
                c.run("inspection", () -> {
                    InspectionService.InspectionView v = inspections.start(new InspectionService.StartIn(template.get("hse"), a.id(), null, null, null, null));
                    v = inspections.answer(v.id(), new InspectionService.Answers(List.of(
                            new InspectionService.AnswerIn("extinguisher", "FAIL", "Out of date since March", List.of(d.photo("Extinguisher label"))),
                            new InspectionService.AnswerIn("pressure", "9.5", null, null),
                            new InspectionService.AnswerIn("exits", "PASS", null, null))));
                    inspections.complete(v.id(), new InspectionService.Complete(v.version(), "Extinguisher to be replaced", null, null));
                });
            }
            if (template.containsKey("boundary")) {
                for (GeoService.FeatureView f : geo.features(null, MapFeature.Kind.PARCEL, null, null)) {
                    c.run("inspection", () -> {
                        InspectionService.InspectionView v = inspections.start(new InspectionService.StartIn(template.get("boundary"), null, null, f.id(),
                                null, null));
                        inspections.answer(v.id(), new InspectionService.Answers(List.of(
                                new InspectionService.AnswerIn("encroachment", "Suspected", "Fresh sand heap at the north-east pillar", null))));
                    });
                    break;
                }
            }
        });
        c.report();
    }

    private static InspectionService.ItemIn item(String key, String label, String type, boolean required, boolean photo, List<String> options,
                                                 List<String> fail, boolean raiseFault) {
        return new InspectionService.ItemIn(key, label, type, required, photo, options, fail, null,
                "pressure".equals(key) ? new java.math.BigDecimal("12") : null, "pressure".equals(key) ? new java.math.BigDecimal("15") : null, raiseFault);
    }

    // ---- the map

    void map(DemoContext d) {
        if (orgs.has(d, "map_feature")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " map");
        Map<UUID, String> branchKey = new HashMap<>();
        d.branch.forEach((k, v) -> branchKey.put(v, k));
        d.as("manager", () -> {
            // the assets around their branch's town, within about a kilometre
            int placed = 0;
            for (AssetService.AssetView a : d.created) {
                if (placed >= 150) break;
                double[] town = TOWNS.getOrDefault(branchKey.get(a.branchId()), ACCRA);
                double lat = town[0] + (d.random.nextDouble() - 0.5) * 0.02;
                double lng = town[1] + (d.random.nextDouble() - 0.5) * 0.02;
                c.run("asset placed", () -> geo.setPosition(a.id(), new GeoService.PositionIn(dec(lat), dec(lng), new BigDecimal(5 + d.random.nextInt(20)))));
                placed++;
            }
            feature(d, c, MapFeature.Kind.PARCEL, "Kumasi campus land", "KSI/LC/0042", "kumasi",
                    square(TOWNS.get("kumasi")[0] + 0.004, TOWNS.get("kumasi")[1] - 0.004, 0.0013), "Leasehold, 99 years from 2001; ground rent due each January");
            feature(d, c, MapFeature.Kind.PARCEL, "Takoradi sea-front plot", "WR/TKD/1187", "takoradi",
                    square(TOWNS.get("takoradi")[0] + 0.002, TOWNS.get("takoradi")[1] + 0.003, 0.0006), "Freehold; boundary pillars checked yearly");
            feature(d, c, MapFeature.Kind.ZONE, "Tema vehicle yard", null, "tema",
                    square(TOWNS.get("tema")[0] - 0.001, TOWNS.get("tema")[1] + 0.001, 0.0008), null);
            feature(d, c, MapFeature.Kind.TOWER, "Tema radio mast", "TWR-TMA-01", "tema",
                    point(TOWNS.get("tema")[0] + 0.003, TOWNS.get("tema")[1] - 0.002), "Shared with the regional broadcaster");
            feature(d, c, MapFeature.Kind.SITE, "Ridgeview head office", null, "head", point(TOWNS.get("head")[0], TOWNS.get("head")[1]), null);
        });
        c.report();
    }

    private void feature(DemoContext d, DemoVolume.Counter c, MapFeature.Kind kind, String name, String reference, String branch, JsonNode geometry,
                         String note) {
        UUID b = d.branch.get(branch);
        if (b == null) return;
        c.run("map feature", () -> geo.create(new GeoService.FeatureIn(null, kind, name, reference, b, null, null, null, geometry, note, null, null)));
    }

    /** A square ring of {@code side} degrees with its south-west corner at (lat, lng). */
    static JsonNode square(double lat, double lng, double side) {
        return JSON.readTree(String.format(Locale.ROOT, "{\"type\":\"Polygon\",\"coordinates\":[[[%.6f,%.6f],[%.6f,%.6f],[%.6f,%.6f],[%.6f,%.6f],[%.6f,%.6f]]]}",
                lng, lat, lng + side, lat, lng + side, lat + side, lng, lat + side, lng, lat));
    }

    static JsonNode point(double lat, double lng) {
        return JSON.readTree(String.format(Locale.ROOT, "{\"type\":\"Point\",\"coordinates\":[%.6f,%.6f]}", lng, lat));
    }

    /**
     * Nothing holds the asset for these purposes. Read in a transaction: outside one, row security shows no
     * organisation's rows, so every asset would look free.
     */
    private boolean unheld(UUID asset, AssetHold.Purpose... purposes) {
        return Boolean.TRUE.equals(readTx.execute(s -> {
            for (AssetHold.Purpose p : purposes) if (!ledger.holdsOf(List.of(asset), p).isEmpty()) return false;
            return true;
        }));
    }

    private static BigDecimal dec(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}
