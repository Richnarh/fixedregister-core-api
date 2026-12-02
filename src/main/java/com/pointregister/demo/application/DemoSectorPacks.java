package com.pointregister.demo.application;

import com.pointregister.platform.PlatformDb;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;

/**
 * The sector packs of Phase 9: one pilot organisation per pack, on the pack's pilot list, with the pack enabled and
 * its assets registered, so every sector's categories, fields, evidence rules, plans and features can be tried by hand
 * while the packs are in their pilot. Each signs in as {@code owner@<sector>.pilot.test} with the demo password.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoSectorPacks {
    private static final Logger log = LoggerFactory.getLogger(DemoSectorPacks.class);
    /** The pack, the pilot organisation's name, its region and town. */
    private static final String[][] PILOTS = {
            {"FLEET", "Asante Transport", "AS", "Kumasi"},
            {"REAL_ESTATE", "Cantonments Estates", "GA", "Accra"},
            {"HEALTHCARE", "Korle Bu Partner Clinic", "GA", "Accra"},
            {"MANUFACTURING", "Tema Bottling Works", "GA", "Tema"},
            {"MINING", "Tarkwa Contract Mining", "WP", "Takoradi"},
            {"BANKING", "Gold Coast Savings and Loans", "GA", "Accra"},
            {"PUBLIC_SECTOR", "Ho Municipal Assembly", "TV", "Ho"},
            {"LAND", "Abuakwa Family Lands", "EP", "Koforidua"},
            {"RELIGIOUS", "Christ Assemblies Ghana", "GA", "Accra"},
            {"AGRICULTURE", "Northern Grains Farm", "NP", "Tamale"},
            {"HOSPITALITY", "Coastline Beach Hotel", "CP", "Cape Coast"},
            {"RETAIL", "Akwaaba Beverages Distribution", "AS", "Kumasi"},
            {"RENTAL_EVENTS", "Kente Events Rentals", "GA", "Accra"},
            {"NGO", "Savannah Water Trust", "UE", "Bolgatanga"},
            {"ENERGY", "Volta LPG and Power", "TV", "Ho"},
            {"TELECOM", "Sunrise Towers Ghana", "BO", "Sunyani"}};

    private final DemoOrganisations orgs;
    private final DemoVolume volume;
    private final PlatformDb platform;
    private final com.pointregister.fleet.application.FleetService fleet;
    private final int assets;

    DemoSectorPacks(DemoOrganisations orgs, DemoVolume volume, PlatformDb platform, com.pointregister.fleet.application.FleetService fleet,
                    @Value("${pointregister.demo.pack-pilot-assets:40}") int assets) {
        this.orgs = orgs;
        this.fleet = fleet;
        this.volume = volume;
        this.platform = platform;
        this.assets = assets;
    }

    void build() {
        if (!platform.enabled()) {
            log.info("Demo data: the sector pack pilots need the platform connection (platform.datasource.*): left out");
            return;
        }
        for (String[] p : PILOTS) {
            String sector = p[0];
            DemoContext d = orgs.context(p[1] + " (" + sector.charAt(0) + sector.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ') + " pilot)",
                    "@" + sector.toLowerCase(Locale.ROOT).replace('_', '-') + ".pilot.test", 9000L + sector.hashCode());
            if (orgs.exists(d.email("owner"))) continue;
            DemoSeeder.part("the " + sector + " pilot", () -> volume.packPilot(d, sector, new String[]{p[2], p[3]}, assets, c -> pilot(c.org, sector)));
        }
        DemoSeeder.part("the Fleet pilot's drivers, fuel, trips and accidents", this::fleet);
    }

    /**
     * The Fleet pilot's own features: drivers (two licences due), two months of fuel and trips on every vehicle with
     * rising odometers, a trip under way, accidents with their damage reports. Once (when it has no driver yet).
     */
    private void fleet() {
        String[] p = PILOTS[0];
        DemoContext d = orgs.context(p[1] + " (Fleet pilot)", "@fleet.pilot.test", 9000L + "FLEET".hashCode());
        if (!orgs.exists(d.email("owner"))) return;
        orgs.load(d, java.util.Map.of(), java.util.Map.of());
        if (orgs.has(d, "fleet_driver")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " fleet");
        java.time.LocalDate today = com.pointregister.utils.AppTime.today();
        java.time.OffsetDateTime now = com.pointregister.utils.AppTime.now();
        java.util.List<UUID> drivers = new java.util.ArrayList<>();
        d.as("owner", () -> {
            String[] names = {"Kwaku Mensah", "Yaw Asante", "Kofi Boateng", "Efua Quaye", "Nana Agyeman", "Abdul Mahama", "Kojo Tetteh", "Ama Ofori"};
            for (int i = 0; i < names.length; i++) {
                int k = i;
                // one licence expired, one expiring this month, the rest well ahead
                java.time.LocalDate expiry = k == 0 ? today.minusDays(4) : k == 1 ? today.plusDays(12) : today.plusMonths(6 + k * 3);
                c.run("driver", () -> drivers.add(fleet.createDriver(new com.pointregister.fleet.application.FleetService.DriverIn(null, null, null,
                        names[k], "+2332440011" + (10 + k), d.branch.get("head"), "DL-" + (480100 + k * 37),
                        k % 3 == 0 ? java.util.List.of("B", "C", "D") : java.util.List.of("B"), expiry, null, null, null)).id()));
            }
        });
        java.util.List<com.pointregister.asset.application.AssetService.AssetView> vehicles = d.created.stream()
                .filter(a -> a.attributes() != null && a.attributes().has("registration_number")).limit(12).toList();
        java.util.Random r = d.random;
        d.as("manager", () -> {
            for (var v : vehicles) {
                double odometer = 20000 + r.nextInt(120000);
                for (int day = 60; day > 0; day -= 7 + r.nextInt(5)) {
                    double before = odometer;
                    odometer += 150 + r.nextInt(450);
                    UUID driver = drivers.isEmpty() ? null : drivers.get(2 + r.nextInt(Math.max(1, drivers.size() - 2)));
                    java.time.OffsetDateTime at = now.minusDays(day);
                    double end = odometer;
                    c.run("trip", () -> {
                        var t = fleet.startTrip(new com.pointregister.fleet.application.FleetService.TripStart(v.id(), driver, "Deliveries",
                                "Depot", "Customer sites", at, java.math.BigDecimal.valueOf(before), null));
                        fleet.endTrip(t.id(), new com.pointregister.fleet.application.FleetService.TripEnd(t.version(), at.plusHours(6),
                                java.math.BigDecimal.valueOf(end), null));
                    });
                    double litres = Math.round((end - before) / (9 + r.nextInt(5)) * 10) / 10.0 + 5;
                    double fillAt = end + 5;
                    odometer = fillAt;
                    c.run("fuel", () -> fleet.logFuel(new com.pointregister.fleet.application.FleetService.FuelIn(v.id(), driver, at.plusHours(7),
                            java.math.BigDecimal.valueOf(litres), java.math.BigDecimal.valueOf(Math.round(litres * 14.2 * 100) / 100.0), "GHS",
                            java.math.BigDecimal.valueOf(fillAt), true, null,
                            com.pointregister.fleet.domain.FleetFuel.Payment.values()[r.nextInt(5)], "Goil " + d.name.split(" ")[0], "RC-" + r.nextInt(99999),
                            null)));
                }
            }
            if (!vehicles.isEmpty()) {
                var v = vehicles.getFirst();
                c.run("open trip", () -> fleet.startTrip(new com.pointregister.fleet.application.FleetService.TripStart(v.id(),
                        drivers.size() > 3 ? drivers.get(3) : null, "Airport pick-up", "Head office", "Kotoka Airport", now.minusHours(2), null, null)));
            }
            for (int i = 0; i < Math.min(3, vehicles.size()); i++) {
                var v = vehicles.get(vehicles.size() - 1 - i);
                int k = i;
                c.run("accident", () -> fleet.reportAccident(new com.pointregister.fleet.application.FleetService.AccidentIn(v.id(),
                        drivers.size() > 4 ? drivers.get(4) : null, now.minusDays(5 + k * 9),
                        new String[]{"Accra-Kumasi road near Nkawkaw", "Spintex Road, Accra", "Tema Motorway roundabout"}[k],
                        new String[]{"Hit a pothole and damaged the front suspension", "Side mirror knocked off by a trotro", "Rear-ended at the roundabout"}[k],
                        com.pointregister.asset.domain.DamageReport.Severity.values()[k % 3], java.math.BigDecimal.valueOf(800 + k * 1500L),
                        k == 2, k == 2 ? "Driver treated for whiplash" : null, "Tema Community 1", "ACC/" + (310 + k), k == 1 ? "Kofi Ansah" : null,
                        k == 1 ? "GW 2231-22" : null, k == 1 ? "Enterprise" : null, null, k == 0, java.util.List.of(d.photo("Accident " + (k + 1))))));
            }
        });
        c.report();
    }

    /** On the pack's pilot list, as the platform console puts it there. */
    private void pilot(UUID organisationId, String sector) {
        platform.inTransaction(jdbc -> jdbc.update("""
                        INSERT INTO sector_pilot (id, organisation_id, sector_code, note, created_at, created_by)
                        VALUES (?, ?, ?, 'Demo pilot', now(), 'demo-data') ON CONFLICT (organisation_id, sector_code) DO NOTHING""",
                UUID.randomUUID(), organisationId, sector));
    }
}
