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
    private final int assets;

    DemoSectorPacks(DemoOrganisations orgs, DemoVolume volume, PlatformDb platform,
                    @Value("${pointregister.demo.pack-pilot-assets:40}") int assets) {
        this.orgs = orgs;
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
    }

    /** On the pack's pilot list, as the platform console puts it there. */
    private void pilot(UUID organisationId, String sector) {
        platform.inTransaction(jdbc -> jdbc.update("""
                        INSERT INTO sector_pilot (id, organisation_id, sector_code, note, created_at, created_by)
                        VALUES (?, ?, ?, 'Demo pilot', now(), 'demo-data') ON CONFLICT (organisation_id, sector_code) DO NOTHING""",
                UUID.randomUUID(), organisationId, sector));
    }
}
