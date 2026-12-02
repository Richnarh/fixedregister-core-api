package com.pointregister.catalogue.application;

import com.pointregister.asset.application.AssetCodes;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The template validator, run on every template file in the repository (the build fails on a bad one), and on
 * broken templates; and the upgrade offer's sums. No Spring, no database.
 */
class SectorTemplatesTest {

    @Test
    void everyTemplateInTheRepositoryIsValid() {
        List<SectorTemplateFile.Template> all = SectorTemplateFiles.load();
        Set<String> sectors = all.stream().map(SectorTemplateFile.Template::sector).collect(Collectors.toSet());
        // the sixteen packs of Phase 9
        assertThat(sectors).contains("FLEET", "REAL_ESTATE", "HEALTHCARE", "MANUFACTURING", "MINING", "BANKING", "PUBLIC_SECTOR", "LAND",
                "RELIGIOUS", "AGRICULTURE", "HOSPITALITY", "RETAIL", "RENTAL_EVENTS", "NGO", "ENERGY", "TELECOM");
        for (SectorTemplateFile.Template t : all) {
            assertThat(t.categories()).as(t.path()).isNotEmpty();
            assertThat(t.fields()).as(t.path()).isNotEmpty();
            // the code pattern is one the register accepts
            if (t.codePattern() != null) AssetCodes.checkPattern(t.codePattern());
            // a template's extras serialise for the catalogue and read back the same
            SectorSetUp.Extras back = SectorUpgrades.extras(t.extrasJson());
            assertThat(back.maintenancePlans()).as(t.path()).isEqualTo(t.plans());
            assertThat(back.evidenceRules()).as(t.path()).isEqualTo(t.evidenceRules());
            assertThat(back.codePattern()).isEqualTo(t.codePattern());
        }
        // sort orders are distinct, so the sign-up list has one order
        assertThat(all.stream().map(SectorTemplateFile.Template::sortOrder).distinct().count()).isEqualTo(all.size());
        assertThat(SectorTemplateFiles.checksum()).isEqualTo(SectorTemplateFiles.checksum());
    }

    @Test
    void aBrokenTemplateIsRefusedWithEveryReason() {
        String yaml = """
                sector: FLEET
                name: Fleet
                description: Vehicles
                release: SOON
                version: 2
                features: [FUEL_LOG, TELEPORT]
                codePattern: "FLT-{CAT}"
                categories:
                  - code: VEHICLES
                    name: Vehicles
                  - code: VEHICLES
                    name: Again
                  - {code: a1, name: Lower}
                fields:
                  - {key: colour, label: Colour, type: SELECT}
                  - {key: plate, label: Plate, type: TEXT, tracked: true, options: [A]}
                  - {key: plate, label: Plate again, type: COLOUR, categories: [BOATS]}
                  - {key: seats, label: Seats, type: INTEGER, validation: {min: 10, max: 2, size: 3}}
                evidenceRules:
                  - {event: DELETED, kind: SMELL, count: 0, categories: [BOATS]}
                maintenancePlans:
                  - {name: Service, categories: [VEHICLES], months: 3, meter: odometer_km, interval: 5000, tasks: [Oil]}
                  - {name: Service, categories: [], tasks: []}
                reports: [register, gossip]
                """;
        SectorTemplateFile.Template t = SectorTemplateFile.parse("templates/fleet/v1.yaml", yaml);
        String problems = String.join("\n", SectorTemplateFile.problems(t, SectorFeatures.KNOWN));
        assertThat(problems).contains("v2.yaml").contains("release: PILOT or LIVE").contains("TELEPORT is not a known feature")
                .contains("{SEQ:n} once").contains("category VEHICLES is listed twice")
                // a code in lower case is read in capitals (a1 is A1, a valid code)
                .doesNotContain("category A1")
                .contains("field colour: a SELECT needs its options").contains("field plate: only a DATE is tracked")
                .contains("field plate: options are for SELECT").contains("field plate: listed twice").contains("unknown category BOATS")
                .contains("field seats: min is above max").contains("validation size")
                .contains("event is REGISTERED or UPDATED").contains("kind is PHOTO").contains("count is 1 to 10")
                .contains("either months, or a meter").contains("maintenance plan Service: listed twice").contains("1 to 30 tasks")
                .contains("gossip is not a report");
    }

    @Test
    void aMeterPlanNeedsANumberFieldAndAFileItsSectorsName() {
        String yaml = """
                sector: MINING
                name: Mining
                description: Heavy equipment
                version: 1
                categories: [{code: TRUCKS, name: Trucks}]
                fields: [{key: hours_note, label: Hours, type: TEXT}]
                maintenancePlans:
                  - {name: 250 hours, categories: [TRUCKS], meter: hours_note, interval: 250, tasks: [Oil]}
                """;
        List<String> problems = SectorTemplateFile.problems(SectorTemplateFile.parse("templates/fleet/v1.yaml", yaml), SectorFeatures.KNOWN);
        assertThat(String.join("\n", problems)).contains("the meter is a number field").contains("the folder is not the sector's code");
        // a release left out is a pilot
        assertThat(SectorTemplateFile.parse("templates/mining/v1.yaml", yaml).release()).isEqualTo("PILOT");
    }

    @Test
    void aPublishedVersionMayChangeItsSectorsDetailsButNotWhatOrganisationsCopy() {
        String base = """
                sector: FLEET
                name: Fleet
                description: Vehicles
                release: PILOT
                version: 1
                features: [FUEL_LOG]
                categories: [{code: CARS, name: Cars}]
                fields: [{key: plate, label: Plate, type: TEXT, validation: {maxLength: 20, pattern: "^[A-Z]"}}]
                """;
        String content = db.migration.R__Sector_templates.content(SectorTemplateFile.parse("templates/fleet/v1.yaml", base));
        // going live, a new feature, a new description: the same content (no new version needed)
        String details = base.replace("release: PILOT", "release: LIVE").replace("[FUEL_LOG]", "[FUEL_LOG, INSPECTIONS]")
                .replace("description: Vehicles", "description: Cars and trucks");
        assertThat(db.migration.R__Sector_templates.content(SectorTemplateFile.parse("templates/fleet/v1.yaml", details))).isEqualTo(content);
        // a field changed: not the same
        String field = base.replace("maxLength: 20", "maxLength: 30");
        assertThat(db.migration.R__Sector_templates.content(SectorTemplateFile.parse("templates/fleet/v1.yaml", field))).isNotEqualTo(content);
        // JSON compares whatever the key order (jsonb keeps its own) and 20 as 20.0
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertThat(db.migration.R__Sector_templates.canonical(json.readTree("{\"b\": 20.0, \"a\": [1, {\"y\": 1, \"x\": 2}]}")))
                .isEqualTo(db.migration.R__Sector_templates.canonical(json.readTree("{\"a\": [1, {\"x\": 2, \"y\": 1}], \"b\": 20}")));
    }

    @Test
    void theHashIgnoresWindowsLineEnds() {
        assertThat(SectorTemplateFile.hash("a: 1\r\nb: 2\r\n")).isEqualTo(SectorTemplateFile.hash("a: 1\nb: 2\n"));
        assertThat(SectorTemplateFile.hash("a: 1\n")).isNotEqualTo(SectorTemplateFile.hash("a: 2\n"));
    }

    @Test
    void anUpgradeOffersWhatIsNewAndSaysSo() {
        SectorTemplateFile.PlanTemplate oil = new SectorTemplateFile.PlanTemplate("Oil", "PREVENTIVE", List.of("CARS"), 3, null, null, "NORMAL",
                List.of(new SectorTemplateFile.Task("Change the oil", null)));
        SectorTemplateFile.PlanTemplate tyres = new SectorTemplateFile.PlanTemplate("Tyres", "INSPECTION", List.of("CARS"), 1, null, null, "NORMAL",
                List.of(new SectorTemplateFile.Task("Tread", "mm")));
        SectorTemplateFile.EvidenceRule photo = new SectorTemplateFile.EvidenceRule("REGISTERED", "PHOTO", 1, List.of(), "A photo");
        SectorTemplateFile.EvidenceRule papers = new SectorTemplateFile.EvidenceRule("REGISTERED", "DOCUMENT", 1, List.of("CARS"), "Papers");
        SectorSetUp.Extras old = new SectorSetUp.Extras("{CAT}-{SEQ:4}", List.of(photo), List.of(oil), List.of("register"));
        SectorSetUp.Extras next = new SectorSetUp.Extras("{CAT}-{SEQ:5}", List.of(photo, papers), List.of(oil, tyres), List.of("register", "missing"));
        SectorSetUp.Extras added = SectorUpgrades.added(old, next);
        assertThat(added.codePattern()).isNull();
        assertThat(added.maintenancePlans()).containsExactly(tyres);
        assertThat(added.evidenceRules()).containsExactly(papers);
        assertThat(added.reports()).containsExactly("missing");
        assertThat(SectorUpgrades.summary("Healthcare", 0, 3, SectorSetUp.Extras.none())).isEqualTo("3 new fields for Healthcare");
        assertThat(SectorUpgrades.summary("Fleet", 1, 1, added))
                .isEqualTo("1 new field, 1 new category, 1 maintenance plan and 1 evidence rule for Fleet");
        assertThat(SectorUpgrades.summary("Land", 0, 0, SectorSetUp.Extras.none())).isEqualTo("Updates for Land");
        assertThat(SectorUpgrades.extras(null).isEmpty()).isTrue();
        assertThat(SectorUpgrades.extras("{}").maintenancePlans()).isEmpty();
    }

    @Test
    void notYamlIsRefused() {
        assertThatThrownBy(() -> SectorTemplateFile.parse("templates/x/v1.yaml", "a: [unclosed")).isInstanceOf(RuntimeException.class);
        // a list at the top is read as nothing, and refused
        SectorTemplateFile.Template t = SectorTemplateFile.parse("templates/x/v1.yaml", "- 1\n- 2\n");
        assertThat(SectorTemplateFile.problems(t, SectorFeatures.KNOWN)).isNotEmpty();
    }
}
