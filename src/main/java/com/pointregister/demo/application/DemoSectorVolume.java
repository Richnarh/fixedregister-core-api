package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.application.AssetService;
import com.pointregister.biological.application.BiologicalService;
import com.pointregister.biological.domain.BioGroup;
import com.pointregister.biological.domain.BioMovement;
import com.pointregister.booking.application.BookingService;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.geo.application.GeoService;
import com.pointregister.geo.domain.MapFeature;
import com.pointregister.inspection.application.InspectionService;
import com.pointregister.site.application.SiteService;
import com.pointregister.site.domain.CustomerSite;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Supplier;

/**
 * Volume for the Phase 9 blocks in Ridgeview, on top of the handful {@link DemoSectorBlocks} makes: every asset on the
 * map with some fifty map features, thirty customer sites with a hundred-odd placements, audits and recoveries, several
 * hundred bookings over four months back and six weeks ahead, nine checklists with several hundred inspections of
 * assets, rooms and land, and a twelve-group farm with six months of movements, counts and valuations. Dates are spread
 * over the past months (the rows' own times are set back after they are made). Each block is added once, guarded by a
 * row of its own.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoSectorVolume {
    private static final ZoneId ZONE = ZoneId.of("Africa/Accra");
    /** The five demo towns' branches, in a stable order. */
    private static final List<String> TOWNS = List.of("head", "tema", "kumasi", "kumasi.annex", "takoradi");
    private static final Map<String, String> PREFIX = Map.of("head", "ACC", "tema", "TMA", "kumasi", "KSI", "kumasi.annex", "KSA", "takoradi", "TKD");
    private static final Map<String, String> TOWN_NAME = Map.of("head", "Accra", "tema", "Tema", "kumasi", "Kumasi", "kumasi.annex", "Kumasi",
            "takoradi", "Takoradi");

    private final GeoService geo;
    private final InspectionService inspections;
    private final BookingService bookings;
    private final AssetLedger ledger;
    private final SiteService sites;
    private final BiologicalService bio;
    private final AssetService assets;
    private final CrudService cs;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    DemoSectorVolume(GeoService geo, InspectionService inspections, BookingService bookings, AssetLedger ledger, SiteService sites,
                     BiologicalService bio, AssetService assets, CrudService cs, PlatformTransactionManager transactions) {
        this.geo = geo;
        this.inspections = inspections;
        this.bookings = bookings;
        this.ledger = ledger;
        this.sites = sites;
        this.bio = bio;
        this.assets = assets;
        this.cs = cs;
        this.tx = new TransactionTemplate(transactions);
        this.readTx = new TransactionTemplate(transactions);
        this.readTx.setReadOnly(true);
    }

    void ridgeview(DemoContext d) {
        Random r = new Random(20261202L);
        map(d, r);
        // sites before bookings: an asset placed at a site is not free to rent
        sites(d, r);
        bookings(d, r);
        inspections(d, r);
        biological(d, r);
    }

    // ---- the map

    /** Every asset around its branch's town, and per town parcels, zones, a mast, outlets, a site and boreholes. */
    void map(DemoContext d, Random r) {
        if (exists(d, "SELECT count(*) > 0 FROM map_feature WHERE organisation_id = :org AND reference = 'ACC/LC/0101'")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " map (volume)");
        Map<UUID, String> branchKey = new HashMap<>();
        d.branch.forEach((k, v) -> branchKey.put(v, k));
        d.as("manager", () -> {
            for (AssetService.AssetView a : d.created) {
                double[] town = DemoSectorBlocks.TOWNS.getOrDefault(branchKey.get(a.branchId()), DemoSectorBlocks.ACCRA);
                double lat = town[0] + (r.nextDouble() - 0.5) * 0.03;
                double lng = town[1] + (r.nextDouble() - 0.5) * 0.03;
                int accuracy = 3 + r.nextInt(30);
                c.run("asset placed", () -> geo.setPosition(a.id(), new GeoService.PositionIn(dec(lat), dec(lng), new BigDecimal(accuracy))));
            }
            String[] parcels = {"School farm plot", "Staff housing plot", "Sports field", "Future annex land"};
            String[] zones = {"Car park", "Loading yard"};
            String[] outlets = {"Market stall", "Roadside kiosk"};
            for (String key : TOWNS) {
                UUID branch = d.branch.get(key);
                double[] t = DemoSectorBlocks.TOWNS.get(key);
                if (branch == null || t == null) continue;
                String p = PREFIX.get(key);
                String town = TOWN_NAME.get(key);
                for (int k = 0; k < parcels.length; k++) {
                    double side = 0.0005 + r.nextDouble() * 0.0015;
                    double lat = t[0] + (r.nextDouble() - 0.5) * 0.04;
                    double lng = t[1] + (r.nextDouble() - 0.5) * 0.04;
                    String ref = String.format(Locale.ROOT, "%s/LC/%04d", p, 101 + k);
                    String note = k % 2 == 0 ? "Freehold; site plan with the Lands Commission" : "Leasehold, 50 years from " + (1998 + 3 * k)
                            + "; ground rent due each January";
                    feature(c, MapFeature.Kind.PARCEL, parcels[k] + ", " + town, ref, branch, DemoSectorBlocks.square(lat, lng, side), note);
                }
                for (int k = 0; k < zones.length; k++) {
                    feature(c, MapFeature.Kind.ZONE, zones[k] + ", " + town, null, branch,
                            DemoSectorBlocks.square(t[0] + (r.nextDouble() - 0.5) * 0.01, t[1] + (r.nextDouble() - 0.5) * 0.01, 0.0004 + r.nextDouble() * 0.0006),
                            null);
                }
                feature(c, MapFeature.Kind.TOWER, "Radio mast, " + town, "TWR-" + p + "-02", branch,
                        DemoSectorBlocks.point(t[0] + (r.nextDouble() - 0.5) * 0.02, t[1] + (r.nextDouble() - 0.5) * 0.02), "Leased roof space; check the guy wires yearly");
                for (String o : outlets) {
                    feature(c, MapFeature.Kind.OUTLET, o + ", " + town, null, branch,
                            DemoSectorBlocks.point(t[0] + (r.nextDouble() - 0.5) * 0.02, t[1] + (r.nextDouble() - 0.5) * 0.02), null);
                }
                feature(c, MapFeature.Kind.SITE, town + " training centre", null, branch,
                        DemoSectorBlocks.point(t[0] + (r.nextDouble() - 0.5) * 0.01, t[1] + (r.nextDouble() - 0.5) * 0.01), null);
                for (int k = 1; k <= 2; k++) {
                    feature(c, MapFeature.Kind.OTHER, "Borehole " + k + ", " + town, "BH-" + p + "-0" + k, branch,
                            DemoSectorBlocks.point(t[0] + (r.nextDouble() - 0.5) * 0.02, t[1] + (r.nextDouble() - 0.5) * 0.02), "Pump serviced every six months");
                }
            }
        });
        c.report();
    }

    private void feature(DemoVolume.Counter c, MapFeature.Kind kind, String name, String reference, UUID branch, tools.jackson.databind.JsonNode geometry,
                         String note) {
        c.run("map feature", () -> geo.create(new GeoService.FeatureIn(null, kind, name, reference, branch, null, null, null, geometry, note, null, null)));
    }

    // ---- customer sites

    /**
     * Thirty outlets across the towns (two of them closed), a hundred-odd assets placed at them over the past months,
     * up to three audits each with a few assets not found, recoveries asked for, some assets back and two lost.
     */
    void sites(DemoContext d, Random r) {
        // the placements have a guard of their own: a light demo made the sites once with nothing to place
        if (exists(d, "SELECT count(*) > 0 FROM site_placement WHERE organisation_id = :org AND agreement_ref = 'AGR-2026-101'")) return;
        boolean sitesMade = exists(d, "SELECT count(*) > 0 FROM customer_site WHERE organisation_id = :org AND code = 'ACC-OUT-101'");
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " sites (volume)");
        String[] kinds = {"Cold Store", "Mini Mart", "Pharmacy", "Chop Bar", "Barbering Salon", "Provision Shop", "Filling Station Shop"};
        String[] places = {"Adum", "Bantama", "Asafo", "Suame", "Osu", "Labone", "Madina", "Community 1", "Community 9", "Market Circle", "Anaji",
                "Effiakuma", "Kasoa", "Tafo", "Ahodwo"};
        String[] contacts = {"Mrs Akua Boatemaa", "Mr Kwabena Ofori", "Ms Adwoa Sarpong", "Mr Ebo Taylor", "Mrs Comfort Arthur", "Mr Issah Mohammed",
                "Ms Selina Tetteh", "Mr Nana Yeboah", "Mrs Gifty Ankrah", "Mr Fiifi Mensah"};
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        d.as("manager", () -> {
            List<AssetService.AssetView> free = new ArrayList<>(d.live(spare(d), DemoContext::free, 400).stream()
                    .filter(a -> unheld(a.id(), AssetHold.Purpose.MOVE)).limit(110).toList());
            // too few spare assets (a light demo): coolers and freezers of the outlets' own
            if (free.size() < 110) free.addAll(register(d, r, c, "OFFICE_EQUIPMENT", new String[]{"Beverage cooler", "Chest freezer",
                    "Display chiller", "Ice cream freezer"}, 110 - free.size(), 2800, 9500, "OUT"));
            List<SiteService.SiteView> made = new ArrayList<>();
            int n = 0;
            if (sitesMade) {
                // the volume's sites from an earlier run, in the order they were made (by the number in their code)
                List<UUID> ids = system(d, () -> cs.sql("""
                                SELECT id FROM customer_site WHERE organisation_id = :org AND deleted_at IS NULL AND code ~ '^[A-Z]{3}-OUT-1[0-3][0-9]$'
                                ORDER BY substring(code from 9)""").param("org", d.org).list(x -> (UUID) x.get(0)));
                for (UUID id : ids) made.add(sites.site(id));
            }
            for (int k = 0; k < 30 && !sitesMade; k++) {
                String key = TOWNS.get(k % TOWNS.size());
                UUID branch = d.branch.get(key);
                double[] t = DemoSectorBlocks.TOWNS.get(key);
                if (branch == null || t == null) continue;
                String code = String.format(Locale.ROOT, "%s-OUT-%03d", PREFIX.get(key), 101 + k);
                String name = places[(k * 7) % places.length] + " " + kinds[k % kinds.length];
                String contact = contacts[k % contacts.length];
                String phone = String.format(Locale.ROOT, "+23324%07d", 4100000 + k * 37);
                double lat = t[0] + (r.nextDouble() - 0.5) * 0.03;
                double lng = t[1] + (r.nextDouble() - 0.5) * 0.03;
                c.run("site", () -> made.add(sites.createSite(new SiteService.SiteIn(null, code, name, null, branch, null,
                        places[(code.hashCode() & 0x7fff) % places.length] + " Road, " + TOWN_NAME.get(key), contact, phone, dec(lat), dec(lng), null,
                        null, null, null, null, null))));
            }
            for (SiteService.SiteView s : made) {
                int index = n++;
                // the last two sites closed (nothing was placed there)
                if (s.status() != CustomerSite.Status.ACTIVE) continue;
                if (index >= made.size() - 2) {
                    c.run("site closed", () -> sites.updateSite(s.id(), new SiteService.SiteIn(s.version(), null, null, null, null, null, null, null, null,
                            null, null, null, "Outlet stopped trading", CustomerSite.Status.CLOSED, null, null, null)));
                    continue;
                }
                int take = Math.min(free.size(), 2 + r.nextInt(4));
                if (take == 0) continue;
                List<UUID> ids = free.subList(0, take).stream().map(AssetService.AssetView::id).toList();
                List<UUID> placedIds = List.copyOf(ids);
                free.subList(0, take).clear();
                int daysAgo = 60 + r.nextInt(110);
                String agreement = String.format(Locale.ROOT, "AGR-2026-%03d", 101 + index);
                BigDecimal deposit = index % 4 == 3 ? null : new BigDecimal(250 * (1 + r.nextInt(4)) + ".00");
                c.run("placement", () -> {
                    sites.place(s.id(), new SiteService.PlaceIn(placedIds, agreement, deposit));
                    stamp(d, "UPDATE site_placement SET placed_at = :t, created_at = :t WHERE site_id = :s", "t", now.minusDays(daysAgo), "s", s.id());
                });
                // audits: none at a few sites, up to three at the others, one a month or so apart
                int audits = index % 5 == 4 ? 0 : 1 + r.nextInt(3);
                for (int a = 0; a < audits; a++) {
                    OffsetDateTime when = now.minusDays(Math.max(1, daysAgo - 20 - a * (daysAgo - 20) / Math.max(1, audits))).withHour(9 + r.nextInt(7));
                    List<SiteService.AuditLineIn> lines = new ArrayList<>();
                    for (UUID id : placedIds) {
                        boolean found = r.nextInt(12) != 0;
                        lines.add(new SiteService.AuditLineIn(id, found, found ? (r.nextInt(6) == 0 ? "Door seal worn" : null) : "Not on the premises; owner says it went for repair"));
                    }
                    double[] t = s.lat() == null ? new double[]{0, 0} : new double[]{s.lat().doubleValue(), s.lng().doubleValue()};
                    c.run("audit", () -> {
                        SiteService.AuditView v = sites.audit(s.id(), new SiteService.AuditIn(lines, s.lat() == null ? null : dec(t[0] + 0.0001),
                                s.lng() == null ? null : dec(t[1] - 0.0001), "Routine outlet audit", null));
                        stamp(d, "UPDATE site_audit SET audited_at = :t, created_at = :t WHERE id = :id", "t", when, "id", v.id());
                    });
                }
                stamp(d, """
                        UPDATE site_placement p SET last_audit_at = (SELECT max(a.audited_at) FROM site_audit a JOIN site_audit_line l ON l.audit_id = a.id
                                                                     WHERE l.placement_id = p.id)
                        WHERE p.site_id = :s AND p.last_audit_at IS NOT NULL""", "s", s.id());
                // what happens next at some of the sites
                if (index % 7 == 1) {
                    c.run("recovery asked", () -> {
                        for (SiteService.PlacementView p : sites.site(s.id()).placements()) {
                            sites.requestRecovery(p.id(), new SiteService.RecoveryRequest("Agreement ends; the outlet is relocating",
                                    LocalDate.now(ZONE).plusDays(10 + r.nextInt(20))));
                        }
                    });
                } else if (index % 7 == 3) {
                    c.run("recovered", () -> {
                        SiteService.PlacementView p = sites.site(s.id()).placements().getFirst();
                        sites.recover(p.id(), new SiteService.Recover(SiteService.Outcome.RECOVERED, null, null, "Collected for servicing"));
                        stamp(d, "UPDATE site_placement SET closed_at = :t WHERE id = :id", "t", now.minusHours(2 + r.nextInt(20)), "id", p.id());
                    });
                } else if (index == 12 || index == 26) {
                    c.run("lost", () -> {
                        SiteService.PlacementView p = sites.site(s.id()).placements().getFirst();
                        sites.recover(p.id(), new SiteService.Recover(SiteService.Outcome.LOST, null, null, "Outlet burgled; police report filed"));
                    });
                }
            }
        });
        c.report();
    }

    // ---- bookings

    /** The note on every booking this part makes: its guard. */
    private static final String MARK = "Booked through the front office";

    private static final String[] CUSTOMERS = {"Grace Mensah", "Kofi Boateng", "St Peter's Youth Fellowship", "Ama Owusu Events", "Kwame Asante",
            "Nana Ama Catering", "Golden Tulip Weddings", "Asante Kotoko Supporters Union", "Ridge Old Students' Association", "Esi Quaye",
            "Accra Chess Club", "Methodist Women's Fellowship", "Yaw Darko (funeral)", "Kumasi Drama Society", "Takoradi Tech Hub",
            "Akosua Frimpong (wedding)", "Harmattan Music Festival", "Parents-Teachers Association", "Rotary Club of Tema", "Sunrise FM"};
    private static final String[] PURPOSES = {"Wedding reception", "Funeral", "Church harvest", "Speech and prize day", "Conference",
            "Workshop", "Birthday party", "Sports day", "Outdoor service", "Graduation"};

    /**
     * Sixteen kits of free assets, each booked back to back from four months ago to six weeks ahead: past ones
     * returned (some with damage charged) or cancelled, a few out now, future ones confirmed, requested or cancelled.
     */
    void bookings(DemoContext d, Random r) {
        if (exists(d, "SELECT count(*) > 0 FROM booking WHERE organisation_id = :org AND note = '" + MARK + "'")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " bookings (volume)");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).withMinute(0).withSecond(0).withNano(0);
        OffsetDateTime first = now.minusDays(120);
        OffsetDateTime last = now.plusDays(45);
        d.as("manager", () -> {
            List<AssetService.AssetView> pool = d.live(spare(d), DemoContext::free, 400).stream()
                    .filter(a -> unheld(a.id(), AssetHold.Purpose.MOVE, AssetHold.Purpose.CUSTODY))
                    .toList();
            // only assets no other booking promises in the whole span
            List<UUID> ids = pool.stream().map(AssetService.AssetView::id).limit(120).toList();
            Set<UUID> open = new HashSet<>();
            if (!ids.isEmpty()) {
                for (BookingService.Availability a : bookings.availability(ids, first, last.plusDays(10), null)) if (a.free()) open.add(a.assetId());
            }
            List<AssetService.AssetView> usable = new ArrayList<>(pool.stream().filter(a -> open.contains(a.id())).limit(48).toList());
            // too few spare assets (a light demo): an event-hire kit of its own
            if (usable.size() < 48) usable.addAll(register(d, r, c, "FURNITURE", new String[]{"Banquet chairs (set of 50)", "Round banquet table",
                    "Tent canopy 10 x 20 m", "Stage platform", "Wedding arch"}, 48 - usable.size(), 1500, 12000, "HIRE"));
            int out = 0;
            for (int kit = 0; kit * 3 < usable.size() && kit < 16; kit++) {
                List<AssetService.AssetView> assets = usable.subList(kit * 3, Math.min(usable.size(), kit * 3 + 1 + kit % 3));
                OffsetDateTime start = first.plusDays(r.nextInt(6)).withHour(8 + r.nextInt(4));
                while (start.isBefore(last)) {
                    OffsetDateTime end = start.plusDays(1 + r.nextInt(4)).withHour(17);
                    String customer = CUSTOMERS[r.nextInt(CUSTOMERS.length)];
                    String phone = r.nextBoolean() ? String.format(Locale.ROOT, "+23320%07d", 1000000 + r.nextInt(8999999)) : null;
                    String purpose = PURPOSES[r.nextInt(PURPOSES.length)];
                    int rate = 40 + 10 * r.nextInt(12);
                    int roll = r.nextInt(100);
                    OffsetDateTime s = start;
                    OffsetDateTime e = end;
                    OffsetDateTime lead = s.minusDays(2 + r.nextInt(12));
                    OffsetDateTime made = lead.isBefore(now) ? lead : now.minusHours(1);
                    if (e.isBefore(now)) {
                        if (roll < 88) {
                            boolean damaged = r.nextInt(7) == 0;
                            int late = r.nextInt(5) == 0 ? 20 : 1;
                            c.run("returned", () -> {
                                BookingService.BookingView b = book(customer, phone, purpose, assets, rate, s, e, true);
                                b = bookings.checkOut(b.id(), new BookingService.CheckOut(b.version(), null));
                                List<BookingService.ReturnItem> items = new ArrayList<>();
                                for (int k = 0; k < assets.size(); k++) {
                                    boolean hit = damaged && k == 0;
                                    items.add(new BookingService.ReturnItem(assets.get(k).id(), hit ? new BigDecimal(50 * (1 + r.nextInt(6)) + ".00") : null,
                                            hit ? (r.nextBoolean() ? "Torn cover" : "Scratched and dented") : null));
                                }
                                bookings.giveBack(b.id(), new BookingService.Return(b.version(), items, null, late > 1 ? "Back late" : null));
                                stamp(d, """
                                        UPDATE booking SET created_at = :made, confirmed_at = :made, checked_out_at = :s, returned_at = :back
                                        WHERE id = :id""", "made", made, "s", s, "back", e.plusHours(late).isBefore(now) ? e.plusHours(late) : now.minusHours(1), "id", b.id());
                            });
                        } else {
                            c.run("cancelled", () -> {
                                BookingService.BookingView b = book(customer, phone, purpose, assets, rate, s, e, r.nextBoolean());
                                bookings.cancel(b.id(), new BookingService.Cancel(r.nextBoolean() ? "Event postponed" : "Customer found another supplier"));
                                stamp(d, "UPDATE booking SET created_at = :made, confirmed_at = CASE WHEN confirmed_at IS NULL THEN NULL ELSE CAST(:made AS timestamptz) END, cancelled_at = :c WHERE id = :id", "made", made, "c", made.plusDays(1), "id", b.id());
                            });
                        }
                    } else if (s.isBefore(now)) {
                        if (out++ < 10) {
                            c.run("out now", () -> {
                                BookingService.BookingView b = book(customer, phone, purpose, assets, rate, s, e, true);
                                bookings.checkOut(b.id(), new BookingService.CheckOut(b.version(), null));
                                stamp(d, "UPDATE booking SET created_at = :made, confirmed_at = :made, checked_out_at = :s WHERE id = :id",
                                        "made", made, "s", s, "id", b.id());
                            });
                        }
                    } else if (roll < 60) {
                        c.run("confirmed", () -> stampMade(d, book(customer, phone, purpose, assets, rate, s, e, true), made, true));
                    } else if (roll < 85) {
                        c.run("requested", () -> stampMade(d, book(customer, phone, purpose, assets, rate, s, e, false), made, false));
                    } else {
                        c.run("cancelled", () -> {
                            BookingService.BookingView b = book(customer, phone, purpose, assets, rate, s, e, false);
                            bookings.cancel(b.id(), new BookingService.Cancel("Customer changed the date"));
                        });
                    }
                    start = end.plusDays(1 + r.nextInt(6)).withHour(8 + r.nextInt(4));
                }
            }
        });
        c.report();
    }

    private BookingService.BookingView book(String customer, String phone, String purpose, List<AssetService.AssetView> assets, int rate,
                                            OffsetDateTime start, OffsetDateTime end, boolean confirm) {
        BigDecimal perDay = new BigDecimal(rate + ".00");
        return bookings.create(new BookingService.NewBooking(null, customer, phone, null, purpose, null, start, end,
                assets.stream().map(a -> new BookingService.ItemIn(a.id(), perDay)).toList(), new BigDecimal(100 * assets.size() + ".00"), "GHS", MARK,
                confirm));
    }

    private void stampMade(DemoContext d, BookingService.BookingView b, OffsetDateTime made, boolean confirmed) {
        stamp(d, confirmed ? "UPDATE booking SET created_at = :made, confirmed_at = :made WHERE id = :id" : "UPDATE booking SET created_at = :made WHERE id = :id",
                "made", made, "id", b.id());
    }

    // ---- inspection checklists

    /** One checklist item; {@code fail}: the values that fail it; min and max for numbers. */
    record Item(String key, String label, String type, boolean required, List<String> options, List<String> fail, String unit, String min,
                        String max, boolean raiseFault) {
        InspectionService.ItemIn in() {
            return new InspectionService.ItemIn(key, label, type, required, false, options, fail, unit, min == null ? null : new BigDecimal(min),
                    max == null ? null : new BigDecimal(max), raiseFault);
        }
    }

    private static Item check(String key, String label) {
        return new Item(key, label, "CHECK", true, null, null, null, null, null, false);
    }

    private static Item passFail(String key, String label, boolean raiseFault) {
        return new Item(key, label, "PASS_FAIL", true, null, null, null, null, null, raiseFault);
    }

    private static Item choice(String key, String label, List<String> options, List<String> fail) {
        return new Item(key, label, "CHOICE", true, options, fail, null, null, null, false);
    }

    private static Item number(String key, String label, String unit, String min, String max) {
        return new Item(key, label, "NUMBER", true, null, null, unit, min, max, false);
    }

    private static Item text(String key, String label) {
        return new Item(key, label, "TEXT", false, null, null, null, null, null, false);
    }

    /** A checklist and what it is used on: ASSET, LOCATION or FEATURE. */
    record Checklist(String name, String kind, String subject, List<Item> items) {
    }

    static final List<Checklist> CHECKLISTS = List.of(
            new Checklist("Classroom safety walk", "SAFETY", "LOCATION", List.of(check("sockets", "Sockets and switches covered"),
                    passFail("exit", "Exit door opens freely", false), choice("desks", "Desks and chairs", List.of("Good", "Some worn", "Broken"), List.of("Broken")),
                    check("board", "Whiteboard secure on the wall"), text("remarks", "Remarks"))),
            new Checklist("Kitchen hygiene check", "HYGIENE", "LOCATION", List.of(check("surfaces", "Surfaces clean"),
                    number("fridge", "Fridge temperature", "°C", "0", "5"), passFail("pests", "No sign of pests", false),
                    choice("bins", "Bins", List.of("Emptied", "Half full", "Overflowing"), List.of("Overflowing")), text("remarks", "Remarks"))),
            new Checklist("Generator weekly check", "PLANT", "ASSET", List.of(number("oil", "Oil level", "%", "40", "100"),
                    number("battery", "Battery voltage", "V", "12", "14.5"), passFail("leaks", "No fuel or oil leaks", false),
                    number("hours", "Running hours since service", "h", "0", "250"), text("remarks", "Remarks"))),
            new Checklist("Vehicle pre-trip check", "VEHICLE", "ASSET", List.of(passFail("tyres", "Tyres and spare", false),
                    passFail("lights", "Lights and indicators", false), choice("fuel", "Fuel", List.of("Full", "Half", "Quarter", "Reserve"), List.of("Reserve")),
                    check("documents", "Roadworthy and insurance in the car"), text("remarks", "Remarks"))),
            new Checklist("ICT equipment check", "ICT", "ASSET", List.of(passFail("boots", "Starts and logs in", false),
                    check("antivirus", "Antivirus up to date"), choice("condition", "Physical condition", List.of("Good", "Fair", "Damaged"), List.of("Damaged")),
                    check("label", "Asset label readable"), text("remarks", "Remarks"))),
            new Checklist("Lab equipment check", "LAB", "ASSET", List.of(passFail("works", "Works as it should", false),
                    check("calibrated", "Calibration in date"), choice("clean", "Cleanliness", List.of("Clean", "Needs cleaning", "Contaminated"),
                            List.of("Contaminated")), text("remarks", "Remarks"))),
            new Checklist("Fire safety check", "FIRE", "ASSET", List.of(passFail("extinguisher", "Extinguisher in date and charged", true),
                    number("pressure", "Pressure", "bar", "12", "15"), check("signage", "Signage in place"), text("remarks", "Remarks"))),
            new Checklist("Furniture condition check", "CONDITION", "ASSET", List.of(choice("state", "Condition", List.of("Good", "Worn", "Broken"),
                    List.of("Broken")), check("stable", "Stable, no wobble"), check("label", "Asset label readable"), text("remarks", "Remarks"))),
            new Checklist("Land boundary walk", "ENCROACHMENT", "FEATURE", List.of(passFail("pillars", "Boundary pillars in place", false),
                    choice("encroachment", "Signs of encroachment", List.of("None", "Suspected", "Building started"), List.of("Building started")),
                    check("signboard", "\"Not for sale\" signboard standing"), text("remarks", "What was seen"))));

    private static final String[] REMARKS = {"All in order", "Cleaned on the spot", "Reported to the caretaker", "Needs a closer look next visit",
            "Spare ordered", "Label replaced"};

    /** Nine checklists; several hundred inspections of assets, rooms and land over four months, most completed. */
    void inspections(DemoContext d, Random r) {
        if (exists(d, "SELECT count(*) > 0 FROM inspection_template WHERE organisation_id = :org AND name = 'Classroom safety walk'")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " inspections (volume)");
        Map<String, UUID> template = new LinkedHashMap<>();
        d.as("manager", () -> {
            for (Checklist k : CHECKLISTS) {
                c.run("checklist", () -> template.put(k.name(), inspections.createTemplate(new InspectionService.TemplateIn(null, k.name(), k.kind(), null, null,
                        k.items().stream().map(Item::in).toList(), true, null)).id()));
            }
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            List<Checklist> forAssets = CHECKLISTS.stream().filter(k -> k.subject().equals("ASSET")).toList();
            List<AssetService.AssetView> assets = d.live(d.created, a -> a.status() != com.pointregister.asset.domain.Asset.Status.DISPOSED
                    && a.status() != com.pointregister.asset.domain.Asset.Status.TRANSFERRED_OUT, 320);
            for (int k = 0; k < assets.size(); k++) {
                Checklist list = forAssets.get(k % forAssets.size());
                UUID asset = assets.get(k).id();
                int times = 1 + r.nextInt(3);
                for (int t = 0; t < times; t++) inspect(d, c, r, template, list, new InspectionService.StartIn(template.get(list.name()), asset, null, null,
                        null, null), now.minusDays(2 + r.nextInt(118)));
            }
            List<Checklist> forRooms = CHECKLISTS.stream().filter(k -> k.subject().equals("LOCATION")).toList();
            for (Map.Entry<String, UUID> room : new TreeMap<>(d.room).entrySet()) {
                Checklist list = forRooms.get(room.getKey().contains("kitchen") ? 1 : 0);
                for (int t = 0; t < 6; t++) inspect(d, c, r, template, list, new InspectionService.StartIn(template.get(list.name()), null, room.getValue(),
                        null, null, null), now.minusDays(3 + t * 20L + r.nextInt(10)));
            }
            Checklist walk = CHECKLISTS.getLast();
            for (GeoService.FeatureView f : geo.features(null, MapFeature.Kind.PARCEL, null, null)) {
                for (int t = 0; t < 3; t++) inspect(d, c, r, template, walk, new InspectionService.StartIn(template.get(walk.name()), null, null, f.id(),
                        null, null), now.minusDays(5 + t * 40L + r.nextInt(15)));
            }
        });
        c.report();
    }

    private void inspect(DemoContext d, DemoVolume.Counter c, Random r, Map<String, UUID> template, Checklist list, InspectionService.StartIn start,
                         OffsetDateTime when) {
        if (start.templateId() == null) return;
        int fate = r.nextInt(100);
        List<InspectionService.AnswerIn> answers = new ArrayList<>();
        boolean partial = fate >= 90;
        for (Item item : list.items()) {
            if (partial && answers.size() >= 2) break;
            String value = answer(item, r);
            if (value == null) continue;
            boolean failed = failed(item, value);
            answers.add(new InspectionService.AnswerIn(item.key(), value, failed ? "Seen on the " + when.toLocalDate() : null, null));
        }
        c.run(fate < 90 ? "inspection" : fate < 96 ? "inspection in progress" : "inspection cancelled", () -> {
            InspectionService.InspectionView v = inspections.start(start);
            v = inspections.answer(v.id(), new InspectionService.Answers(answers));
            OffsetDateTime done = when.plusMinutes(15 + r.nextInt(75));
            if (fate < 90) {
                inspections.complete(v.id(), new InspectionService.Complete(v.version(), r.nextInt(4) == 0 ? REMARKS[r.nextInt(REMARKS.length)] : null, null, null));
                stamp(d, "UPDATE inspection SET started_at = :s, created_at = :s, completed_at = :e WHERE id = :id", "s", when, "e", done, "id", v.id());
            } else if (fate < 96) {
                stamp(d, "UPDATE inspection SET started_at = :s, created_at = :s WHERE id = :id", "s", when, "id", v.id());
            } else {
                inspections.cancel(v.id(), new InspectionService.Cancel("Started on the wrong item"));
                stamp(d, "UPDATE inspection SET started_at = :s, created_at = :s WHERE id = :id", "s", when, "id", v.id());
            }
            stamp(d, "UPDATE inspection_answer SET answered_at = :t WHERE inspection_id = :id", "t", when.plusMinutes(10), "id", v.id());
        });
    }

    /** An answer, mostly a passing one; null leaves an optional item blank. */
    static String answer(Item item, Random r) {
        boolean bad = r.nextInt(100) < 9;
        return switch (item.type()) {
            case "CHECK" -> bad ? "false" : "true";
            case "PASS_FAIL" -> bad ? "FAIL" : r.nextInt(30) == 0 ? "NA" : "PASS";
            case "CHOICE" -> bad && item.fail() != null ? item.fail().getFirst() : item.options().get(r.nextInt(Math.max(1, item.options().size() - 1)));
            case "NUMBER" -> {
                double min = Double.parseDouble(item.min());
                double max = Double.parseDouble(item.max());
                double v = bad ? max + (max - min) * 0.2 : min + r.nextDouble() * (max - min);
                yield BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).toPlainString();
            }
            case "TEXT" -> r.nextInt(4) == 0 ? REMARKS[r.nextInt(REMARKS.length)] : null;
            default -> null;
        };
    }

    static boolean failed(Item item, String value) {
        return switch (item.type()) {
            case "CHECK" -> value.equals("false");
            case "PASS_FAIL" -> value.equals("FAIL");
            case "CHOICE" -> item.fail() != null && item.fail().contains(value);
            case "NUMBER" -> new BigDecimal(value).compareTo(new BigDecimal(item.max())) > 0 || new BigDecimal(value).compareTo(new BigDecimal(item.min())) < 0;
            default -> false;
        };
    }

    // ---- biological assets

    /** A group of the farm: what it is, where, its opening quantity and price, and how it moves each month. */
    record Herd(String code, String name, BioGroup.Kind kind, String species, String unit, String branch, int opening, double price,
                        double costToSell, double births, double deaths, double sales, double purchases, double harvest, String market) {
    }

    static final List<Herd> HERDS = List.of(
            new Herd("BROILER-1", "Broiler house 1", BioGroup.Kind.POULTRY, "Cobb 500 broilers", "bird", "kumasi.annex", 2000, 45, 5, 0, 0.02, 0.25, 0.22, 0,
                    "Kejetia poultry traders"),
            new Herd("LAYER-C", "Layer flock C", BioGroup.Kind.POULTRY, "Isa Brown layers", "bird", "kumasi.annex", 1500, 75, 5, 0, 0.015, 0.03, 0, 0,
                    "Kejetia market traders"),
            new Herd("GUINEA", "Guinea fowl run", BioGroup.Kind.POULTRY, "Guinea fowl", "bird", "kumasi.annex", 300, 90, 6, 0.08, 0.02, 0.05, 0, 0,
                    "Aboabo market"),
            new Herd("PIGS", "Piggery", BioGroup.Kind.LIVESTOCK, "Large White pigs", "head", "kumasi.annex", 60, 1400, 7, 0.12, 0.01, 0.08, 0, 0,
                    "Suame butchers"),
            new Herd("CATTLE", "Cattle kraal", BioGroup.Kind.LIVESTOCK, "Sanga cattle", "head", "kumasi", 35, 6500, 8, 0.03, 0.005, 0.03, 0, 0,
                    "Aboabo livestock market"),
            new Herd("SHEEP", "Sheep flock", BioGroup.Kind.LIVESTOCK, "Djallonke sheep", "head", "kumasi", 80, 1100, 8, 0.07, 0.01, 0.05, 0, 0,
                    "Aboabo livestock market"),
            new Herd("RABBITS", "Rabbitry", BioGroup.Kind.LIVESTOCK, "New Zealand White rabbits", "head", "takoradi", 120, 120, 5, 0.2, 0.03, 0.12, 0, 0,
                    "Takoradi market circle"),
            new Herd("POND-3", "Tilapia pond 3", BioGroup.Kind.FISH, "Nile tilapia", "kg", "kumasi.annex", 1200, 26, 3, 0.15, 0.01, 0, 0, 0.12,
                    "Fish traders"),
            new Herd("CATFISH", "Catfish tanks", BioGroup.Kind.FISH, "African catfish", "kg", "takoradi", 900, 30, 3, 0.14, 0.01, 0, 0, 0.1,
                    "Takoradi fish market"),
            new Herd("CASSAVA", "Cassava field", BioGroup.Kind.CROP, "Cassava (Bankye Hemaa)", "kg", "kumasi.annex", 8000, 2.2, 4, 0.1, 0, 0, 0, 0.06,
                    "Gari processors"),
            new Herd("TEAK", "Teak plantation", BioGroup.Kind.TREE, "Teak", "tree", "kumasi", 1800, 180, 10, 0, 0.002, 0, 0, 0, "Timber buyers"),
            new Herd("HIVES", "Apiary", BioGroup.Kind.OTHER, "Honey bee colonies", "hive", "takoradi", 40, 400, 5, 0.03, 0.01, 0, 0.02, 0,
                    "Beekeepers' association"));

    /**
     * Twelve groups opened six months ago; each month births, deaths, sales, purchases and harvests, a count at the
     * month's end (some short) and a valuation at a price that drifts, so the summary and the books have a history.
     */
    void biological(DemoContext d, Random r) {
        if (exists(d, "SELECT count(*) > 0 FROM bio_group WHERE organisation_id = :org AND code = 'BROILER-1'")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " biological assets (volume)");
        LocalDate today = LocalDate.now(ZONE);
        LocalDate opened = today.minusDays(180);
        d.as("manager", () -> {
            Map<String, UUID> group = new LinkedHashMap<>();
            Map<String, BigDecimal> held = new HashMap<>();
            Map<String, Double> price = new HashMap<>();
            for (Herd h : HERDS) {
                UUID branch = d.branch.getOrDefault(h.branch(), d.branch.get("head"));
                if (branch == null) continue;
                BigDecimal value = BigDecimal.valueOf(h.opening() * h.price()).setScale(2, RoundingMode.HALF_UP);
                c.run("group", () -> group.put(h.code(), bio.createGroup(new BiologicalService.GroupIn(null, h.code(), h.name(), h.kind(), h.species(),
                        h.unit(), branch, null, null, opened, new BigDecimal(h.opening()), value, "School farm", null, null)).id()));
                held.put(h.code(), new BigDecimal(h.opening()));
                price.put(h.code(), h.price());
            }
            for (int m = 0; m < 6; m++) {
                LocalDate base = opened.plusDays(30L * m);
                for (Herd h : HERDS) {
                    UUID id = group.get(h.code());
                    if (id == null) continue;
                    double p = price.get(h.code());
                    move(c, held, h, id, BioMovement.Kind.BIRTH, h.births(), base.plusDays(3 + r.nextInt(5)), null, h.kind() == BioGroup.Kind.CROP
                            || h.kind() == BioGroup.Kind.FISH ? "Growth this month" : "Born on the farm", r, today);
                    move(c, held, h, id, BioMovement.Kind.PURCHASE, h.purchases(), base.plusDays(8 + r.nextInt(4)), p * 0.95, "Akate Farms", r, today);
                    move(c, held, h, id, BioMovement.Kind.DEATH, h.deaths(), base.plusDays(12 + r.nextInt(4)), null, null, r, today);
                    move(c, held, h, id, BioMovement.Kind.SALE, h.sales(), base.plusDays(17 + r.nextInt(4)), p * (1.05 + r.nextDouble() * 0.1), h.market(), r, today);
                    move(c, held, h, id, BioMovement.Kind.HARVEST, h.harvest(), base.plusDays(21 + r.nextInt(3)), p, h.market(), r, today);
                    if (h.code().equals("BROILER-1") && m == 2) move(c, held, h, id, BioMovement.Kind.CULL, 0.01, base.plusDays(24), p * 0.5, "Local buyers", r, today);
                }
                // fingerlings moved from pond 3 to the catfish tanks' spare tank once (both counted in kg)
                LocalDate transfer = base.plusDays(25);
                if (m == 3 && !transfer.isAfter(today) && group.containsKey("POND-3") && group.containsKey("CATFISH")) {
                    c.run("transfer", () -> {
                        List<BiologicalService.MovementView> v = bio.move(group.get("POND-3"), new BiologicalService.MoveIn(BioMovement.Kind.TRANSFER_OUT,
                                new BigDecimal("40"), transfer, null, null, null, "Restocking the spare tank", group.get("CATFISH")));
                        held.put("POND-3", v.getFirst().quantityAfter());
                        held.put("CATFISH", v.getLast().quantityAfter());
                    });
                }
                LocalDate counted = base.plusDays(27);
                LocalDate valued = base.plusDays(28);
                if (valued.isAfter(today)) continue;
                for (Herd h : HERDS) {
                    UUID id = group.get(h.code());
                    if (id == null) continue;
                    BigDecimal expected = held.get(h.code());
                    // most counts agree; now and then a few short
                    BigDecimal short_ = r.nextInt(4) == 0 ? expected.multiply(new BigDecimal("0.01")).setScale(0, RoundingMode.CEILING) : BigDecimal.ZERO;
                    BigDecimal found = expected.subtract(short_).max(BigDecimal.ZERO);
                    c.run("count", () -> {
                        bio.count(id, new BiologicalService.CountIn(counted, found, short_.signum() > 0 ? "Monthly count; some unaccounted for" : "Monthly count"));
                        held.put(h.code(), found);
                    });
                    double next = price.get(h.code()) * (0.96 + r.nextDouble() * 0.1);
                    price.put(h.code(), next);
                    c.run("valuation", () -> bio.value(id, new BiologicalService.ValueIn(valued, money(next), BigDecimal.valueOf(h.costToSell()).setScale(2, RoundingMode.HALF_UP),
                            h.market() + " prices", null)));
                }
            }
        });
        c.report();
    }

    /** A movement of a share of the group (rounded down; none when that is 0 or the date is still to come). */
    private void move(DemoVolume.Counter c, Map<String, BigDecimal> held, Herd h, UUID id, BioMovement.Kind kind, double share, LocalDate on, Double unitPrice,
                      String counterparty, Random r, LocalDate today) {
        if (share <= 0 || on.isAfter(today)) return;
        BigDecimal now = held.get(h.code());
        BigDecimal quantity = now.multiply(BigDecimal.valueOf(share * (0.7 + r.nextDouble() * 0.6))).setScale(0, RoundingMode.DOWN);
        if (quantity.signum() <= 0) return;
        String reason = switch (kind) {
            case DEATH -> h.kind() == BioGroup.Kind.TREE ? "Storm damage" : r.nextBoolean() ? "Disease" : "Heat stress";
            case PURCHASE -> "Restocking";
            case SALE -> "Market day";
            case HARVEST -> "Partial harvest";
            case CULL -> "Culled after vet inspection";
            default -> counterparty;
        };
        c.run("movement", () -> {
            List<BiologicalService.MovementView> v = bio.move(id, new BiologicalService.MoveIn(kind, quantity, on, unitPrice == null ? null : money(unitPrice),
                    null, kind == BioMovement.Kind.BIRTH ? null : counterparty, reason, null));
            held.put(h.code(), v.getFirst().quantityAfter());
        });
    }

    // ---- helpers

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

    /**
     * Assets the volume registers for itself when the register has too few spare ones: in store at the five towns'
     * branches, bought in the past two years, of a General Business category.
     */
    private List<AssetService.AssetView> register(DemoContext d, Random r, DemoVolume.Counter c, String categoryCode, String[] names, int count,
                                                  int costLow, int costHigh, String series) {
        UUID category = d.leaves("GENERAL_BUSINESS").stream().filter(x -> x.code().equals(categoryCode)).map(x -> x.id()).findFirst().orElse(null);
        if (category == null || count <= 0) return List.of();
        List<AssetService.AssetView> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String key = TOWNS.get(i % TOWNS.size());
            UUID branch = d.branch.get(key);
            if (branch == null) continue;
            int serial = 500 + i;
            String name = names[i % names.length] + " " + series + "-" + (100 + i);
            LocalDate bought = LocalDate.now(ZONE).minusDays(150 + r.nextInt(570));
            BigDecimal cost = new BigDecimal(costLow + r.nextInt(costHigh - costLow) + ".00");
            c.run("asset registered", () -> {
                AssetService.AssetView a = assets.create(new AssetService.NewAsset(category, branch, null, null, null, null, name, "Demo asset",
                        com.pointregister.asset.domain.Asset.Status.IN_STORE, com.pointregister.asset.domain.Asset.Condition.GOOD,
                        com.pointregister.asset.domain.Asset.Condition.GOOD, bought, cost, "GHS", "Melcom Ltd", "INV-" + series + "-" + serial,
                        bought.plusDays(7), null, d.attributes("GENERAL_BUSINESS", category, serial)));
                out.add(a);
                d.created.add(a);
                double[] town = DemoSectorBlocks.TOWNS.getOrDefault(key, DemoSectorBlocks.ACCRA);
                geo.setPosition(a.id(), new GeoService.PositionIn(dec(town[0] + (r.nextDouble() - 0.5) * 0.03), dec(town[1] + (r.nextDouble() - 0.5) * 0.03),
                        new BigDecimal(10)));
            });
        }
        return out;
    }

    /** The assets after the first 120: those are the hand-made story assets other demo parts pick from. */
    private static List<AssetService.AssetView> spare(DemoContext d) {
        return d.created.subList(Math.min(d.created.size(), 120), d.created.size());
    }

    private boolean exists(DemoContext d, String sql) {
        return Boolean.TRUE.equals(system(d, () -> cs.sql(sql).param("org", d.org).scalar(Boolean.class)));
    }

    /** Sets a row's own times back (the demo spreads what it makes over the past months). */
    private void stamp(DemoContext d, String sql, Object... params) {
        system(d, () -> {
            var q = cs.sql(sql);
            for (int i = 0; i < params.length; i += 2) q = q.param((String) params[i], params[i + 1]);
            return q.update();
        });
    }

    private <T> T system(DemoContext d, Supplier<T> work) {
        return SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), d.org, null);
            return work.get();
        }));
    }

    private static BigDecimal money(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal dec(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}
