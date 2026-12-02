package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sector packs, end to end (Phase 9): the migration loads every template of the repository; a sector in its pilot is
 * offered to its pilot organisations only; enabling a pack copies its categories and fields (tracked dates
 * tracked), its evidence rules, its maintenance plans (paused), its code pattern, and switches its features on; a
 * newer version is offered as an upgrade, skipped by one organisation and taken by another, whose own changes stay.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SectorPackFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_sector_packs");
    }

    Member pilot;
    Member second;
    Member outsider;

    @Test
    @Order(1)
    void theMigrationLoadedThePacksAndPilotsStayHidden() {
        pilot = signUp("Pilot Transport Ltd", "owner@pilot.test");
        second = signUp("Second Haulage Ltd", "owner@second.test");
        outsider = signUp("Outsider Ltd", "owner@outsider.test");
        JsonNode open = ok(api.get("/sectors", null)).data();
        // Education and General Business are live; the sixteen packs are in their pilot
        assertThat(open.toString()).contains("EDUCATION").contains("GENERAL_BUSINESS").doesNotContain("FLEET");
        assertThat(ok(api.get("/organisation/sectors/available", outsider.token())).data().toString()).doesNotContain("FLEET");
        assertThat(api.post("/organisation/sectors", outsider.token(), Map.of("sectorCodes", List.of("FLEET"))).error())
                .isEqualTo("SECTOR_UNKNOWN");
        // the platform console puts the first two on the pilot list (as its own connection would)
        for (Member m : List.of(pilot, second)) {
            String org = ok(api.get("/organisation", m.token())).data().path("id").asString();
            TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'FLEET')");
        }
        // what the catalogue holds of every published pack reads back as its file says: a later change to a file's
        // sector details (features, release) is then told apart from a change to what organisations copy
        try (java.sql.Connection c = TestDatabases.connectAsOwner(dbUrl)) {
            for (var t : com.pointregister.catalogue.application.SectorTemplateFiles.load()) {
                try (var s = c.prepareStatement("SELECT id, CAST(extras AS text) FROM sector_template WHERE sector_code = ? AND template_version = ?")) {
                    s.setString(1, t.sector());
                    s.setInt(2, t.version());
                    try (var r = s.executeQuery()) {
                        assertThat(r.next()).as(t.path()).isTrue();
                        assertThat(db.migration.R__Sector_templates.publishedContent(c, (java.util.UUID) r.getObject(1), r.getString(2)))
                                .as(t.path()).isEqualTo(db.migration.R__Sector_templates.content(t));
                    }
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        JsonNode available = ok(api.get("/organisation/sectors/available", pilot.token())).data();
        assertThat(available.toString()).contains("FLEET").contains("PILOT").contains("FUEL_LOG");
    }

    @Test
    @Order(2)
    void enablingAPackSetsUpEverythingItBrings() {
        for (Member m : List.of(pilot, second)) {
            ok(api.post("/organisation/sectors", m.token(), Map.of("sectorCodes", List.of("FLEET"))));
        }
        JsonNode categories = ok(api.get("/categories?sector=FLEET", pilot.token())).data();
        assertThat(categories.toString()).contains("VEHICLES").contains("CARS").contains("TRACKING_DEVICES");
        JsonNode fields = ok(api.get("/fields?sector=FLEET", pilot.token())).data();
        assertThat(fields.toString()).contains("registration_number").contains("insurance_expiry").contains("odometer_km");
        // its expiry dates are tracked from the start
        JsonNode tracked = ok(api.get("/organisation/tracked-fields", pilot.token())).data();
        boolean insurance = false;
        for (JsonNode f : tracked) if ("insurance_expiry".equals(f.path("key").asString())) insurance = f.path("tracked").asBoolean();
        assertThat(insurance).as(tracked.toString()).isTrue();
        // its evidence rules, its plans (paused), its code pattern and its features
        assertThat(ok(api.get("/evidence-rules", pilot.token())).data().toString()).contains("The DVLA registration document");
        JsonNode plans = ok(api.get("/maintenance-plans?active=false&size=50", pilot.token())).data().path("pageResult");
        assertThat(plans.toString()).contains("Service every 5,000 km").contains("Monthly safety inspection");
        for (JsonNode p : plans) assertThat(p.path("active").asBoolean()).isFalse();
        assertThat(ok(api.get("/maintenance-plans?active=true", pilot.token())).data().path("pageResult").size()).isZero();
        assertThat(ok(api.get("/asset-codes/settings", pilot.token())).data().toString()).contains("FLT-{CAT}-{SEQ:4}");
        assertThat(ok(api.get("/organisation/features", pilot.token())).data().toString()).contains("FUEL_LOG").contains("TRACKER");
        assertThat(ok(api.get("/organisation/features", outsider.token())).data().size()).isZero();
        // the sector switcher lists the organisation's own sectors, once each, after sign-in too
        assertThat(ok(api.get("/me", pilot.token())).data().path("accessibleSectors").toString()).contains("FLEET");
        assertThat(ok(api.get("/me", pilot.token())).data().path("accessibleSectors").size()).isEqualTo(1);
        assertThat(ok(api.get("/me", outsider.token())).data().path("accessibleSectors").size()).isZero();
        JsonNode signedIn = ok(api.post("/auth/login", null, Map.of("email", "owner@outsider.test", "password", PASSWORD))).data();
        assertThat(signedIn.path("session").path("accessibleSectors").size()).isZero();
        // an asset of the pack takes the pack's code
        String cars = category(pilot, "FLEET", "CARS");
        // the pack makes the registration number required
        assertThat(api.post("/assets", pilot.token(), Map.of("categoryId", cars, "branchId", pilot.homeBranchId(), "name", "No plates")).error())
                .isEqualTo("ATTRIBUTES_INVALID");
        JsonNode car = asset(pilot, cars, pilot.homeBranchId(), "Toyota Corolla", "185000", "2025-02-01", 96,
                Map.of("registration_number", "GR 4521-25", "fuel_type", "Petrol", "insurance_expiry", "2027-01-31"));
        assertThat(car.path("code").asString()).startsWith("FLT-CARS-");
    }

    @Test
    @Order(3)
    void aNewerVersionIsOfferedSkippedAndTaken() {
        publishVersionTwo();
        // the second organisation renamed a field before the upgrade: its name must stay
        JsonNode fields = ok(api.get("/fields?sector=FLEET", second.token())).data();
        String tyre = null;
        long tyreVersion = 0;
        for (JsonNode f : fields) {
            if ("tyre_size".equals(f.path("key").asString())) {
                tyre = f.path("id").asString();
                tyreVersion = f.path("version").asLong();
            }
        }
        assertThat(tyre).isNotNull();
        ok(api.patch("/fields/" + tyre, second.token(), Map.of("version", tyreVersion, "label", "Tyre size (our naming)")));

        for (Member m : List.of(pilot, second)) {
            JsonNode offers = ok(api.get("/organisation/sectors/upgrades", m.token())).data();
            assertThat(offers.size()).isEqualTo(1);
            JsonNode offer = offers.get(0);
            assertThat(offer.path("fromVersion").asInt()).isEqualTo(1);
            assertThat(offer.path("toVersion").asInt()).isEqualTo(2);
            assertThat(offer.path("summary").asString())
                    .isEqualTo("1 new field, 1 new category and 1 maintenance plan for Fleet and Transport");
        }
        // a stale version is refused; an unknown action too
        assertThat(api.post("/organisation/sectors/FLEET/upgrade", pilot.token(), Map.of("version", 1, "action", "SKIP")).error())
                .isEqualTo("VERSION_CONFLICT");
        assertThat(api.post("/organisation/sectors/FLEET/upgrade", pilot.token(), Map.of("version", 2, "action", "MAYBE")).error())
                .isEqualTo("ACTION_INVALID");
        // the pilot skips it: the offer goes, nothing changes
        assertThat(ok(api.post("/organisation/sectors/FLEET/upgrade", pilot.token(), Map.of("version", 2, "action", "SKIP"))).data().size()).isZero();
        assertThat(ok(api.get("/organisation/sectors/upgrades", pilot.token())).data().size()).isZero();
        assertThat(ok(api.get("/categories?sector=FLEET", pilot.token())).data().toString()).doesNotContain("ELECTRIC_VEHICLES");
        // the second takes it: what is new comes in, its own changes stay
        assertThat(ok(api.post("/organisation/sectors/FLEET/upgrade", second.token(), Map.of("version", 2, "action", "ACCEPT"))).data().size()).isZero();
        assertThat(ok(api.get("/categories?sector=FLEET", second.token())).data().toString()).contains("ELECTRIC_VEHICLES");
        JsonNode after = ok(api.get("/fields?sector=FLEET", second.token())).data();
        assertThat(after.toString()).contains("charging_connector").contains("Tyre size (our naming)");
        assertThat(ok(api.get("/maintenance-plans?active=false&size=50", second.token())).data().path("pageResult").toString()).contains("Tyre rotation");
        JsonNode mine = ok(api.get("/organisation/sectors", second.token())).data();
        assertThat(mine.toString()).contains("\"templateVersion\":2");
        // and there is nothing left to take
        assertThat(api.post("/organisation/sectors/FLEET/upgrade", second.token(), Map.of("version", 2, "action", "ACCEPT")).error())
                .isEqualTo("UPGRADE_NONE");
        assertThat(ok(api.get("/audit-log?size=50", second.token())).data().toString()).contains("SECTOR_UPGRADED");
    }

    @Test
    @Order(4)
    void theFirstTwoSectorsSwitchTheSharedBlocksOn() {
        ok(api.post("/organisation/sectors", outsider.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(ok(api.get("/organisation/features", outsider.token())).data().toString())
                .contains("MAP").contains("INSPECTIONS").contains("BOOKINGS").contains("THIRD_PARTY_SITES").doesNotContain("BIOLOGICAL_ASSETS");
        ok(api.post("/organisation/sectors", outsider.token(), Map.of("sectorCodes", List.of("EDUCATION"))));
        assertThat(ok(api.get("/organisation/features", outsider.token())).data().toString()).contains("BIOLOGICAL_ASSETS");
    }

    /** Version 2 of Fleet, as the loader would publish it: everything of v1, an electric vehicles category, a field and a plan. */
    private void publishVersionTwo() {
        TestDatabases.exec(dbUrl, """
                DO $$
                DECLARE v1 uuid; v2 uuid := gen_random_uuid();
                BEGIN
                    SELECT id INTO v1 FROM sector_template WHERE sector_code = 'FLEET' AND template_version = 1;
                    INSERT INTO sector_template (id, sector_code, template_version, is_current, notes, content_hash, extras)
                    SELECT v2, 'FLEET', 2, false, 'Second release', 'test',
                           jsonb_set(extras, '{maintenancePlans}', (extras -> 'maintenancePlans') || jsonb_build_array(jsonb_build_object(
                               'name', 'Tyre rotation', 'type', 'PREVENTIVE', 'categories', jsonb_build_array('CARS'), 'months', 6,
                               'priority', 'NORMAL', 'tasks', jsonb_build_array(jsonb_build_object('text', 'Rotate the tyres')))))
                    FROM sector_template WHERE id = v1;
                    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
                    SELECT gen_random_uuid(), v2, code, parent_code, name, sort_order FROM template_category
                    WHERE template_id = v1 AND parent_code IS NULL;
                    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
                    SELECT gen_random_uuid(), v2, code, parent_code, name, sort_order FROM template_category
                    WHERE template_id = v1 AND parent_code IS NOT NULL;
                    INSERT INTO template_category (id, template_id, code, parent_code, name, sort_order)
                    VALUES (gen_random_uuid(), v2, 'ELECTRIC_VEHICLES', 'VEHICLES', 'Electric vehicles', 60);
                    INSERT INTO template_field (id, template_id, field_key, label, field_type, required, options, unit, validation, help_text,
                                                category_codes, sort_order, tracked)
                    SELECT gen_random_uuid(), v2, field_key, label, field_type, required, options, unit, validation, help_text, category_codes,
                           sort_order, tracked FROM template_field WHERE template_id = v1;
                    INSERT INTO template_field (id, template_id, field_key, label, field_type, options, category_codes, sort_order)
                    VALUES (gen_random_uuid(), v2, 'charging_connector', 'Charging connector', 'SELECT', '["Type 2", "CCS2", "CHAdeMO"]',
                            '{ELECTRIC_VEHICLES}', 999);
                    UPDATE sector_template SET is_current = false WHERE id = v1;
                    UPDATE sector_template SET is_current = true WHERE id = v2;
                END
                $$""");
    }
}
