package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.FieldRules;
import com.pointregister.catalogue.domain.FieldType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Every row of an import checked against a hand-made context. No Spring, no database. */
class ImportCheckTest {
    static final UUID DESKS = UUID.randomUUID();
    static final ImportCheck.Branch HEAD = new ImportCheck.Branch(UUID.randomUUID(), "HQ", "Head office");
    static final ImportCheck.Branch EAST = new ImportCheck.Branch(UUID.randomUUID(), "B2", "East campus");
    static final UUID ROOM = UUID.randomUUID();
    static final UUID MEMBER = UUID.randomUUID();

    static ImportCheck.Context context(List<ImportCheck.Branch> open) {
        List<FieldRules.Spec> fields = List.of(
                new FieldRules.Spec("seats", "Seats", FieldType.INTEGER, false, List.of(), null),
                new FieldRules.Spec("material", "Material", FieldType.SELECT, true, List.of("Wood", "Metal"), null));
        Map<String, ImportCheck.Branch> byName = new HashMap<>();
        for (ImportCheck.Branch b : open) {
            byName.put(b.code().toLowerCase(), b);
            byName.put(b.name().toLowerCase(), b);
        }
        return new ImportCheck.Context("EDUCATION",
                Map.of("DESKS", new ImportCheck.Category(DESKS, "DESKS", fields)),
                Set.of("seats", "material", "serial_number"), open, byName,
                Map.of("r101", new ImportCheck.Location(ROOM, HEAD.id(), true),
                        "old", new ImportCheck.Location(UUID.randomUUID(), HEAD.id(), false),
                        "e1", new ImportCheck.Location(UUID.randomUUID(), EAST.id(), true)),
                Set.of("ORG|DSK-1"), Set.of("tag-9"), b -> "ORG", Map.of("ama@school.test", MEMBER));
    }

    static ImportSheet.Parsed sheet(List<Map<String, Object>> rows) {
        List<ImportSheet.Row> out = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(List.of("category", "name"));
        for (int i = 0; i < rows.size(); i++) {
            out.add(new ImportSheet.Row(i + 3, rows.get(i)));
            keys.addAll(rows.get(i).keySet());
        }
        return new ImportSheet.Parsed(new ArrayList<>(keys), out, List.of());
    }

    @Test
    void aGoodRowIsPreparedWithItsDefaults() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("category", "desks");
        row.put("name", "Desk 1");
        row.put("location", "R101");
        row.put("custodian", " Ama@School.test ");
        row.put("acquired_condition", "good");
        row.put("acquisition_date", LocalDate.of(2026, 9, 1));
        row.put("acquisition_cost", "450");
        row.put("f.seats", 2.0);
        row.put("f.material", "wood");
        ImportCheck.Result r = ImportCheck.check(sheet(List.of(row)), context(List.of(HEAD)));
        assertThat(r.problems()).isEmpty();
        ImportCheck.Prepared p = r.rows().getFirst();
        assertThat(p.branch()).isEqualTo(HEAD);
        assertThat(p.locationId()).isEqualTo(ROOM);
        assertThat(p.custodianMembershipId()).isEqualTo(MEMBER);
        assertThat(p.status()).isEqualTo(Asset.Status.IN_USE);
        assertThat(p.currentCondition()).isEqualTo(Asset.Condition.GOOD);
        assertThat(p.currency()).isEqualTo("GHS");
        assertThat(p.code()).isNull();
        assertThat(p.attributes().toString()).isEqualTo("{\"seats\":2,\"material\":\"Wood\"}");
    }

    @Test
    void everyProblemIsReportedByRowAndColumnAndNothingIsPrepared() {
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("category", "CHAIRS");
        bad.put("name", " ");
        bad.put("status", "DISPOSED");
        bad.put("acquisition_cost", "-5");
        bad.put("acquisition_date", "soon");
        Map<String, Object> wrongBranch = new LinkedHashMap<>();
        wrongBranch.put("category", "DESKS");
        wrongBranch.put("name", "Desk 2");
        wrongBranch.put("branch", "HQ");
        wrongBranch.put("location", "E1");
        wrongBranch.put("custodian", "nobody@school.test");
        wrongBranch.put("code", "dsk-1");
        wrongBranch.put("tag_code", "TAG-9");
        wrongBranch.put("f.seats", "two");
        wrongBranch.put("f.serial_number", "SN");
        Map<String, Object> good = new LinkedHashMap<>();
        good.put("category", "DESKS");
        good.put("name", "Desk 3");
        good.put("branch", "east campus");
        good.put("f.material", "Metal");
        ImportCheck.Result r = ImportCheck.check(sheet(List.of(bad, wrongBranch, good)), context(List.of(HEAD, EAST)));
        assertThat(r.valid()).isFalse();
        assertThat(r.rows()).isEmpty();
        assertThat(problems(r, 3)).containsKeys("category", "name", "status", "acquisition_cost", "acquisition_date", "branch");
        assertThat(problems(r, 3).get("branch")).isEqualTo("Branch is required");
        Map<String, String> second = problems(r, 4);
        assertThat(second.get("location")).contains("another branch");
        assertThat(second.get("custodian")).contains("No active member").contains("nobody@school.test");
        assertThat(second.get("code")).contains("DSK-1").contains("used by another asset");
        assertThat(second.get("tag_code")).contains("Another asset has the tag");
        assertThat(second.get("f.seats")).contains("Seats is not a number");
        assertThat(second.get("f.serial_number")).contains("has no field serial_number");
        assertThat(second.get("f.material")).contains("Material is required");
        assertThat(problems(r, 5)).isEmpty();
    }

    @Test
    void codesAndTagsMustDifferWithinTheFile() {
        Map<String, Object> a = new LinkedHashMap<>(Map.of("category", "DESKS", "name", "A", "code", "x-1", "tag_code", "T1", "f.material", "Wood"));
        Map<String, Object> b = new LinkedHashMap<>(Map.of("category", "DESKS", "name", "B", "code", "X-1", "tag_code", "t1", "f.material", "Wood"));
        ImportCheck.Result r = ImportCheck.check(sheet(List.of(a, b)), context(List.of(HEAD)));
        assertThat(problems(r, 3)).isEmpty();
        assertThat(problems(r, 4)).containsOnlyKeys("code", "tag_code");
        assertThat(problems(r, 4).get("code")).contains("in the file twice");
    }

    @Test
    void fileProblemsComeFirst() {
        ImportSheet.Parsed unknown = new ImportSheet.Parsed(List.of("category", "name", "colour", "f.wings"), List.of(), List.of());
        assertThat(ImportCheck.check(unknown, context(List.of(HEAD))).problems()).extracting(ImportCheck.Problem::column)
                .containsExactly("colour", "f.wings");
        ImportSheet.Parsed noName = new ImportSheet.Parsed(List.of("category"), List.of(), List.of());
        assertThat(ImportCheck.check(noName, context(List.of(HEAD))).problems()).singleElement()
                .extracting(ImportCheck.Problem::message).asString().contains("name is missing");
        ImportSheet.Parsed empty = new ImportSheet.Parsed(List.of("category", "name"), List.of(), List.of());
        assertThat(ImportCheck.check(empty, context(List.of(HEAD))).problems()).singleElement()
                .extracting(ImportCheck.Problem::message).asString().contains("no assets");
        ImportSheet.Parsed broken = new ImportSheet.Parsed(List.of(), List.of(), List.of("The file could not be read"));
        assertThat(ImportCheck.check(broken, context(List.of(HEAD))).problems()).extracting(ImportCheck.Problem::row).containsOnly(0);
    }

    @Test
    void noOpenBranchIsSaidPlainly() {
        Map<String, Object> row = new LinkedHashMap<>(Map.of("category", "DESKS", "name", "A", "f.material", "Wood"));
        assertThat(problems(ImportCheck.check(sheet(List.of(row)), context(List.of())), 3).get("branch"))
                .contains("no open branch");
    }

    private static Map<String, String> problems(ImportCheck.Result r, int row) {
        Map<String, String> out = new LinkedHashMap<>();
        for (ImportCheck.Problem p : r.problems()) if (p.row() == row) out.putIfAbsent(p.column(), p.message());
        return out;
    }
}
