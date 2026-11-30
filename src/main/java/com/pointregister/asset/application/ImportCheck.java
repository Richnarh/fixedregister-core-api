package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.application.FieldRules;
import com.pointregister.exception.ApiError;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

/**
 * Checks every row of an import against what the organisation has, and prepares each valid row for registering. Pure:
 * the caller loads the categories, fields, branches, locations and codes once ({@link Context}), so ten thousand rows
 * cost no queries here.
 */
public final class ImportCheck {
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private ImportCheck() {
    }

    public record Category(UUID id, String code, List<FieldRules.Spec> fields) {
    }

    /** {@code code} is the branch code, else its tree label (what a pattern's {BRANCH} prints). */
    public record Branch(UUID id, String code, String name) {
    }

    public record Location(UUID id, UUID branchId, boolean active) {
    }

    /**
     * What the rows are checked against, for one sector:
     * <ul>
     *   <li>its visible categories by code, and every visible field key of the sector;</li>
     *   <li>the open branches the importer reaches, found by code, label or name (all lower case);</li>
     *   <li>the open and closed locations by lower-case code;</li>
     *   <li>the active members by lower-case email (a custodian);</li>
     *   <li>the codes already registered ({@code scopeKey|CODE}) and the tag codes in use (lower case);</li>
     *   <li>how a row's sector and branch give its code's scope key.</li>
     * </ul>
     */
    public record Context(String sectorCode, Map<String, Category> categories, Set<String> fieldKeys, List<Branch> openBranches,
                          Map<String, Branch> branchesByName, Map<String, Location> locations, Set<String> registeredCodes,
                          Set<String> usedTags, Function<Branch, String> scopeKey, Map<String, UUID> custodians) {
    }

    /** One problem: the spreadsheet row (0 for the file), the column key (null for the row) and what is wrong. */
    public record Problem(int row, String column, String message) {
    }

    /** A row ready to register. {@code code} null: generate one. */
    public record Prepared(int row, Category category, Branch branch, UUID locationId, UUID custodianMembershipId, String code,
                           String tagCode, String name,
                           String description, Asset.Status status, Asset.Condition acquiredCondition,
                           Asset.Condition currentCondition, LocalDate acquisitionDate, BigDecimal acquisitionCost, String currency,
                           String supplier, String invoiceNumber, ObjectNode attributes) {
    }

    public record Result(List<Prepared> rows, List<Problem> problems) {
        public boolean valid() {
            return problems.isEmpty();
        }
    }

    public static Result check(ImportSheet.Parsed parsed, Context ctx) {
        List<Problem> problems = new ArrayList<>();
        for (String e : parsed.fileErrors()) problems.add(new Problem(0, null, e));
        for (String key : parsed.keys()) {
            if (key != null && !ImportRules.knownColumn(key, ctx.fieldKeys())) {
                problems.add(new Problem(0, key, "Unknown column " + key + ": start from this sector's template."));
            }
        }
        for (String required : ImportRules.REQUIRED) {
            if (!parsed.keys().contains(required)) problems.add(new Problem(0, required, "The column " + required + " is missing."));
        }
        if (!problems.isEmpty()) return new Result(List.of(), problems);
        if (parsed.rows().isEmpty()) return new Result(List.of(), List.of(new Problem(0, null, "The sheet has no assets.")));

        List<Prepared> out = new ArrayList<>();
        Set<String> codesInFile = new HashSet<>();
        Set<String> tagsInFile = new HashSet<>();
        for (ImportSheet.Row row : parsed.rows()) {
            int before = problems.size();
            Prepared p = row(row, ctx, problems, codesInFile, tagsInFile);
            if (problems.size() == before && p != null) out.add(p);
        }
        return new Result(problems.isEmpty() ? out : List.of(), problems);
    }

    private static Prepared row(ImportSheet.Row row, Context ctx, List<Problem> problems, Set<String> codesInFile, Set<String> tagsInFile) {
        int n = row.number();
        Map<String, Object> v = row.values();
        Errors e = new Errors(n, problems);

        Category category = null;
        String categoryCode = e.get("category", () -> ImportRules.text(v.get("category")));
        if (categoryCode == null) e.add("category", "Category is required");
        else {
            category = ctx.categories().get(categoryCode.toUpperCase(Locale.ROOT));
            if (category == null) e.add("category", "No visible category of this sector has the code " + categoryCode);
        }
        String name = e.get("name", () -> AssetRules.name(ImportRules.text(v.get("name"))));

        Branch branch = null;
        String branchText = e.get("branch", () -> ImportRules.text(v.get("branch")));
        if (branchText != null) {
            branch = ctx.branchesByName().get(branchText.toLowerCase(Locale.ROOT));
            if (branch == null) e.add("branch", "No open branch you reach is called " + branchText);
        } else if (ctx.openBranches().size() == 1) {
            branch = ctx.openBranches().getFirst();
        } else {
            e.add("branch", ctx.openBranches().isEmpty() ? "There is no open branch to register assets in" : "Branch is required");
        }

        UUID locationId = null;
        String locationCode = e.get("location", () -> ImportRules.text(v.get("location")));
        if (locationCode != null) {
            Location l = ctx.locations().get(locationCode.toLowerCase(Locale.ROOT));
            if (l == null) e.add("location", "No location has the code " + locationCode);
            else if (!l.active()) e.add("location", "The location " + locationCode + " is closed");
            else if (branch != null && !l.branchId().equals(branch.id())) e.add("location", "The location " + locationCode + " is in another branch");
            else locationId = l.id();
        }
        UUID custodianId = null;
        String custodian = e.get("custodian", () -> ImportRules.text(v.get("custodian")));
        if (custodian != null) {
            custodianId = ctx.custodians() == null ? null : ctx.custodians().get(custodian.toLowerCase(Locale.ROOT));
            if (custodianId == null) e.add("custodian", "No active member has the email " + custodian);
        }

        Asset.Status status = e.get("status", () -> {
            Asset.Status s = ImportRules.choice(Asset.Status.class, v.get("status"));
            return s == null ? Asset.Status.IN_USE : AssetRules.settableStatus(s);
        });
        Asset.Condition acquired = e.get("acquired_condition", () -> ImportRules.choice(Asset.Condition.class, v.get("acquired_condition")));
        Asset.Condition current = e.get("current_condition", () -> ImportRules.choice(Asset.Condition.class, v.get("current_condition")));
        LocalDate date = e.get("acquisition_date", () -> ImportRules.date(v.get("acquisition_date")));
        BigDecimal cost = e.get("acquisition_cost", () -> AssetService.cost(ImportRules.number(v.get("acquisition_cost"))));
        String currency = e.get("currency", () -> {
            String c = ImportRules.text(v.get("currency"));
            return c == null ? "GHS" : AssetService.currency(c);
        });

        String code = e.get("code", () -> {
            String c = ImportRules.text(v.get("code"));
            return c == null ? null : AssetCodes.normalise(c);
        });
        if (code != null && branch != null) {
            String key = ctx.scopeKey().apply(branch) + "|" + code;
            if (!codesInFile.add(key)) e.add("code", "The code " + code + " is in the file twice");
            else if (ctx.registeredCodes().contains(key)) e.add("code", "The code " + code + " is or was used by another asset");
        }
        String tag = e.get("tag_code", () -> AssetRules.code(ImportRules.text(v.get("tag_code"))));
        if (tag != null) {
            if (!tagsInFile.add(tag.toLowerCase(Locale.ROOT))) e.add("tag_code", "The tag " + tag + " is in the file twice");
            else if (ctx.usedTags().contains(tag.toLowerCase(Locale.ROOT))) e.add("tag_code", "Another asset has the tag " + tag);
        }

        ObjectNode attributes = NODES.objectNode();
        if (category != null) {
            Map<String, FieldRules.Spec> fields = new LinkedHashMap<>();
            category.fields().forEach(f -> fields.put(f.key(), f));
            ObjectNode raw = NODES.objectNode();
            for (Map.Entry<String, Object> cell : v.entrySet()) {
                if (!cell.getKey().startsWith(ImportRules.FIELD_PREFIX)) continue;
                String key = cell.getKey().substring(ImportRules.FIELD_PREFIX.length());
                FieldRules.Spec spec = fields.get(key);
                if (spec == null) {
                    e.add(cell.getKey(), "Category " + category.code() + " has no field " + key);
                    continue;
                }
                try {
                    JsonNode value = ImportRules.attribute(spec.type(), cell.getValue());
                    if (value != null) raw.set(key, value);
                } catch (IllegalArgumentException ex) {
                    e.add(cell.getKey(), spec.label() + " " + ex.getMessage());
                }
            }
            FieldRules.Result checked = FieldRules.checkValues(category.fields(), raw);
            // unknown keys were reported above; what remains are the fields' own rules
            checked.errors().forEach((key, message) -> e.add(ImportRules.FIELD_PREFIX + key, message));
            attributes = checked.attributes();
        }

        if (!e.clean()) return null;
        return new Prepared(n, category, branch, locationId, custodianId, code, tag, name, ImportRules.text(v.get("description")), status, acquired,
                current != null ? current : acquired, date, cost, currency, ImportRules.text(v.get("supplier")),
                ImportRules.text(v.get("invoice_number")), attributes);
    }

    /** Collects a row's problems; {@link #get} turns an ApiError or IllegalArgumentException into one. */
    private static final class Errors {
        private final int row;
        private final List<Problem> problems;
        private boolean clean = true;

        Errors(int row, List<Problem> problems) {
            this.row = row;
            this.problems = problems;
        }

        void add(String column, String message) {
            problems.add(new Problem(row, column, message));
            clean = false;
        }

        <T> T get(String column, java.util.function.Supplier<T> value) {
            try {
                return value.get();
            } catch (ApiError ex) {
                add(column, ex.getMessage());
            } catch (IllegalArgumentException ex) {
                add(column, label(column) + " " + ex.getMessage());
            }
            return null;
        }

        boolean clean() {
            return clean;
        }

        private static String label(String column) {
            String s = column.replace('_', ' ');
            return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }
}
