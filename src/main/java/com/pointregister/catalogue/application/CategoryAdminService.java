package com.pointregister.catalogue.application;

import com.pointregister.catalogue.domain.*;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.text.Normalizer;
import java.util.*;

/**
 * Changes to the organisation's categories and fields (CATEGORY_MANAGE): add a category under a parent, rename, hide
 * or reorder it; add a custom field, change its label, required flag, options, unit, settings, order and the
 * categories it belongs to, or hide it. A field's key and type never change, so asset attributes stay readable.
 * Saves go through JPA, so the entity listener writes the field diffs to the audit log.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class CategoryAdminService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;
    private final OrgCounters counters;
    private final CategoryService categories;
    private final com.pointregister.access.application.AccessService access;

    private final List<FieldUsage> usage;
    private final List<CatalogueUsage> uses;
    private final com.pointregister.audit.application.AuditService audit;

    public CategoryAdminService(CrudService cs, OrgCounters counters, CategoryService categories,
                                com.pointregister.access.application.AccessService access, List<FieldUsage> usage,
                                List<CatalogueUsage> uses, com.pointregister.audit.application.AuditService audit) {
        this.usage = List.copyOf(usage);
        this.uses = List.copyOf(uses);
        this.audit = audit;
        this.cs = cs;
        this.counters = counters;
        this.categories = categories;
        this.access = access;
    }

    /** A new category; {@code code} is made from the name when left out. */
    public record NewCategory(String sectorCode, UUID parentId, String name, String code, Integer sortOrder,
                              Integer usefulLifeMonths) {
    }

    /** Only the fields sent change; {@code version} is the one read. {@code clearUsefulLife: true} empties the useful life. */
    public record CategoryChange(Long version, String name, Boolean hidden, Integer sortOrder, Integer usefulLifeMonths,
                                 Boolean clearUsefulLife) {
    }

    /** A new custom field; {@code key} is made from the label when left out. */
    public record NewField(String sectorCode, String key, String label, FieldType type, Boolean required, List<String> options,
                           String unit, JsonNode validation, String helpText, Integer sortOrder, List<UUID> categoryIds) {
    }

    /** Only the fields sent change; {@code categoryIds} replaces the list (empty: the whole sector). */
    public record FieldChange(Long version, String label, Boolean required, List<String> options, String unit,
                              JsonNode validation, String helpText, Boolean hidden, Integer sortOrder, List<UUID> categoryIds) {
    }

    /**
     * 400 {@code SECTOR_NOT_ENABLED}; 404 {@code CATEGORY_NOT_FOUND} for a parent the organisation does not have or of
     * another sector; 400 {@code CATEGORY_TOO_DEEP} past level {@value SectorService#MAX_CATEGORY_DEPTH}; 409
     * {@code CATEGORY_CODE_TAKEN}.
     */
    @Transactional
    public CategoryService.CategoryView createCategory(NewCategory in) {
        String sector = requireEnabled(in.sectorCode());
        String name = requireText(in.name(), "Enter the category name.", "NAME_REQUIRED", 120);
        AssetCategory parent = null;
        if (in.parentId() != null) {
            parent = category(in.parentId());
            if (!parent.getSectorCode().equals(sector)) throw categoryNotFound();
            if (parent.getDepth() >= SectorService.MAX_CATEGORY_DEPTH) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Categories go " + SectorService.MAX_CATEGORY_DEPTH
                        + " levels deep at most.", "CATEGORY_TOO_DEEP");
            }
        }
        String code;
        if (in.code() != null && !in.code().isBlank()) {
            code = in.code().trim().toUpperCase(Locale.ROOT);
            if (!code.matches(CODE)) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A code is 2 to 40 capital letters, digits or _, starting with a letter.",
                        "CODE_INVALID");
            }
            if (categoryCodeTaken(sector, code)) {
                throw new ApiError(HttpStatus.CONFLICT, "Another category of this sector has the code " + code + ".", "CATEGORY_CODE_TAKEN");
            }
        } else {
            code = unique(codeFrom(name), c -> categoryCodeTaken(sector, c), 40);
        }
        UUID organisationId = CurrentUser.organisationId();
        String label = "c" + counters.next(organisationId, SectorService.CATEGORY_LABEL);
        AssetCategory c = new AssetCategory();
        c.setId(JavaUtils.genId());
        c.setOrganisationId(organisationId);
        c.setSectorCode(sector);
        c.setParentId(parent == null ? null : parent.getId());
        c.setLabel(label);
        c.setPath(parent == null ? label : parent.getPath() + "." + label);
        c.setDepth(parent == null ? 1 : parent.getDepth() + 1);
        c.setCode(code);
        c.setName(name);
        c.setSortOrder(in.sortOrder() != null ? in.sortOrder() : nextCategoryOrder(sector, c.getParentId()));
        c.setUsefulLifeMonths(usefulLife(in.usefulLifeMonths()));
        saveUnique(c, "uq_asset_category_code", "Another category of this sector has the code " + code + ".", "CATEGORY_CODE_TAKEN");
        return view(c);
    }

    @Transactional
    public CategoryService.CategoryView updateCategory(UUID id, CategoryChange change) {
        AssetCategory c = category(id);
        checkVersion(c.getVersion(), change.version());
        if (change.name() != null) c.setName(requireText(change.name(), "Enter the category name.", "NAME_REQUIRED", 120));
        if (change.hidden() != null) c.setHidden(change.hidden());
        if (change.sortOrder() != null) c.setSortOrder(change.sortOrder());
        if (change.usefulLifeMonths() != null) c.setUsefulLifeMonths(usefulLife(change.usefulLifeMonths()));
        if (Boolean.TRUE.equals(change.clearUsefulLife())) c.setUsefulLifeMonths(null);
        cs.save(c);
        cs.flush();
        return view(c);
    }

    /**
     * 400 {@code SECTOR_NOT_ENABLED}, {@code FIELD_SETTINGS_INVALID}, {@code KEY_INVALID}; 404
     * {@code CATEGORY_NOT_FOUND} for a category the organisation does not have or of another sector; 409
     * {@code FIELD_KEY_TAKEN}.
     */
    @Transactional
    public CategoryService.FieldView createField(NewField in) {
        String sector = requireEnabled(in.sectorCode());
        String label = requireText(in.label(), "Enter the field label.", "LABEL_REQUIRED", 80);
        if (in.type() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the field type.", "FIELD_SETTINGS_INVALID");
        FieldRules.Settings settings = settings(in.type(), in.options(), in.validation());
        String key;
        if (in.key() != null && !in.key().isBlank()) {
            key = in.key().trim().toLowerCase(Locale.ROOT);
            if (!key.matches(KEY)) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A key is 2 to 40 small letters, digits or _, starting with a letter.", "KEY_INVALID");
            }
            if (fieldKeyTaken(sector, key)) {
                throw new ApiError(HttpStatus.CONFLICT, "Another field of this sector has the key " + key + ".", "FIELD_KEY_TAKEN");
            }
        } else {
            key = unique(codeFrom(label).toLowerCase(Locale.ROOT), k -> fieldKeyTaken(sector, k), 40);
        }
        List<AssetCategory> linked = categoriesOf(sector, in.categoryIds());

        FieldDefinition f = new FieldDefinition();
        f.setId(JavaUtils.genId());
        f.setOrganisationId(CurrentUser.organisationId());
        f.setSectorCode(sector);
        f.setKey(key);
        f.setLabel(label);
        f.setType(in.type());
        f.setRequired(Boolean.TRUE.equals(in.required()));
        f.setOptions(JSON.writeValueAsString(settings.options()));
        f.setValidation(JSON.writeValueAsString(settings.validation()));
        f.setUnit(JavaUtils.trimToNull(in.unit()));
        f.setHelpText(JavaUtils.trimToNull(in.helpText()));
        f.setSortOrder(in.sortOrder() != null ? in.sortOrder() : nextFieldOrder(sector));
        saveUnique(f, "uq_field_definition_key", "Another field of this sector has the key " + key + ".", "FIELD_KEY_TAKEN");
        link(f, linked);
        cs.flush();
        return fieldView(f);
    }

    @Transactional
    public CategoryService.FieldView updateField(UUID id, FieldChange change) {
        FieldDefinition f = FieldDefinition.query(cs.getEm()).where(FieldDefinition._id, id)
                .andWhereIsNull(FieldDefinition._deletedAt).execute();
        if (f == null || !access.sectorScope().reaches(f.getSectorCode())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Field not found", "FIELD_NOT_FOUND");
        }
        checkVersion(f.getVersion(), change.version());
        if (change.label() != null) f.setLabel(requireText(change.label(), "Enter the field label.", "LABEL_REQUIRED", 80));
        if (change.required() != null) f.setRequired(change.required());
        if (change.hidden() != null) f.setHidden(change.hidden());
        if (change.sortOrder() != null) f.setSortOrder(change.sortOrder());
        if (change.unit() != null) f.setUnit(JavaUtils.trimToNull(change.unit()));
        if (change.helpText() != null) f.setHelpText(JavaUtils.trimToNull(change.helpText()));
        if (change.options() != null || change.validation() != null) {
            List<String> options = change.options() != null ? change.options() : FieldRules.options(f.getOptions());
            JsonNode validation = change.validation() != null ? change.validation() : JSON.readTree(f.getValidation());
            FieldRules.Settings settings = settings(f.getType(), options, validation);
            // an option assets still hold stays until they are changed
            List<String> removed = removedOptions(FieldRules.options(f.getOptions()), settings.options());
            if (!removed.isEmpty()) {
                Map<String, Long> inUse = new TreeMap<>();
                for (FieldUsage u : usage) u.optionUses(f.getSectorCode(), f.getKey(), f.getType(), removed).forEach((k, v) -> inUse.merge(k, v, Long::sum));
                if (!inUse.isEmpty()) {
                    throw new ApiError(HttpStatus.CONFLICT, "Assets still use " + String.join(", ", inUse.keySet())
                            + ". Change them first, or hide the field.", "OPTION_IN_USE", inUse);
                }
            }
            f.setOptions(JSON.writeValueAsString(settings.options()));
            f.setValidation(JSON.writeValueAsString(settings.validation()));
        }
        if (change.categoryIds() != null) {
            List<AssetCategory> linked = categoriesOf(f.getSectorCode(), change.categoryIds());
            for (CategoryField old : CategoryField.query(cs.getEm()).where(CategoryField._fieldId, f.getId()).list()) cs.delete(old);
            cs.flush();
            link(f, linked);
        }
        cs.save(f);
        cs.flush();
        return fieldView(f);
    }

    // ---- deleting (only what was never used; the rest is archived, that is hidden)

    /** {@code version} read and the name typed to confirm. */
    public record Removal(Long version, String confirmName) {
    }

    /** {@code GET /categories/{id}/delete-check}: whether the Delete button shows, else why (404 {@code CATEGORY_NOT_FOUND}). */
    public CatalogueDeleteRules.DeleteCheck categoryDeleteCheck(UUID id) {
        return categoryCheck(category(id));
    }

    /**
     * {@code DELETE /categories/{id}}: the rules checked again; the category and its field links go, written to the
     * audit log. 400 {@code CONFIRM_NAME_MISMATCH}; 409 {@code TEMPLATE_NOT_DELETABLE}, {@code CATEGORY_IN_USE},
     * {@code VERSION_CONFLICT}.
     */
    @Transactional
    public void deleteCategory(UUID id, Removal in) {
        AssetCategory c = category(id);
        checkVersion(c.getVersion(), in == null ? null : in.version());
        CatalogueDeleteRules.requireName(in.confirmName(), c.getName());
        // two deletes or a delete and an edit of the category run one after the other
        cs.getEm().lock(c, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        CatalogueDeleteRules.requireDeletable(categoryCheck(c), "CATEGORY");
        for (CategoryField link : CategoryField.query(cs.getEm()).where(CategoryField._categoryId, c.getId()).list()) cs.delete(link);
        c.setDeletedAt(com.pointregister.utils.AppTime.now());
        cs.save(c);
        cs.flush();
        audit.record(c.getOrganisationId(), CurrentUser.id(), "CATEGORY_DELETED", "asset_category", c.getId(),
                Map.of("name", c.getName(), "code", c.getCode(), "sectorCode", c.getSectorCode()));
    }

    /** {@code GET /fields/{id}/delete-check}: as for a category (404 {@code FIELD_NOT_FOUND}). */
    public CatalogueDeleteRules.DeleteCheck fieldDeleteCheck(UUID id) {
        return fieldCheck(field(id));
    }

    /**
     * {@code DELETE /fields/{id}}: as for a category; 409 {@code FIELD_IN_USE}. A field never used has no values, so
     * no asset's attributes change.
     */
    @Transactional
    public void deleteField(UUID id, Removal in) {
        FieldDefinition f = field(id);
        checkVersion(f.getVersion(), in == null ? null : in.version());
        CatalogueDeleteRules.requireName(in.confirmName(), f.getLabel());
        cs.getEm().lock(f, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        CatalogueDeleteRules.requireDeletable(fieldCheck(f), "FIELD");
        for (CategoryField link : CategoryField.query(cs.getEm()).where(CategoryField._fieldId, f.getId()).list()) cs.delete(link);
        f.setDeletedAt(com.pointregister.utils.AppTime.now());
        cs.save(f);
        cs.flush();
        audit.record(f.getOrganisationId(), CurrentUser.id(), "FIELD_DELETED", "field_definition", f.getId(),
                Map.of("label", f.getLabel(), "key", f.getKey(), "sectorCode", f.getSectorCode()));
    }

    private CatalogueDeleteRules.DeleteCheck categoryCheck(AssetCategory c) {
        if (c.getTemplateCode() != null) return CatalogueDeleteRules.check(true, List.of(), "category");
        List<CatalogueUsage.Use> found = new ArrayList<>();
        long children = AssetCategory.query(cs.getEm()).where(AssetCategory._parentId, c.getId())
                .andWhereIsNull(AssetCategory._deletedAt).count();
        if (children > 0) {
            found.add(new CatalogueUsage.Use("SUBCATEGORIES", CatalogueDeleteRules.count(children, "sub-category", "sub-categories"), children));
        }
        // a field linked to no category applies to the whole sector: one linked only here would widen to every category
        long onlyHere = 0;
        for (CategoryField link : CategoryField.query(cs.getEm()).where(CategoryField._categoryId, c.getId()).list()) {
            FieldDefinition f = cs.findById(FieldDefinition.class, link.getFieldId()).orElse(null);
            if (f == null || f.getDeletedAt() != null) continue;
            boolean elsewhere = CategoryField.query(cs.getEm()).where(CategoryField._fieldId, f.getId()).list().stream()
                    .anyMatch(l -> !l.getCategoryId().equals(c.getId())
                            && cs.findById(AssetCategory.class, l.getCategoryId()).map(o -> o.getDeletedAt() == null).orElse(false));
            if (!elsewhere) onlyHere++;
        }
        if (onlyHere > 0) {
            found.add(new CatalogueUsage.Use("FIELDS_ONLY_HERE",
                    CatalogueDeleteRules.count(onlyHere, "field linked only to it", "fields linked only to it"), onlyHere));
        }
        for (CatalogueUsage u : uses) found.addAll(u.categoryUses(c.getSectorCode(), c.getId()));
        return CatalogueDeleteRules.check(false, found, "category");
    }

    private CatalogueDeleteRules.DeleteCheck fieldCheck(FieldDefinition f) {
        if (f.getTemplateKey() != null) return CatalogueDeleteRules.check(true, List.of(), "field");
        List<CatalogueUsage.Use> found = new ArrayList<>();
        for (CatalogueUsage u : uses) found.addAll(u.fieldUses(f.getSectorCode(), f.getKey()));
        return CatalogueDeleteRules.check(false, found, "field");
    }

    private FieldDefinition field(UUID id) {
        FieldDefinition f = FieldDefinition.query(cs.getEm()).where(FieldDefinition._id, id)
                .andWhereIsNull(FieldDefinition._deletedAt).execute();
        if (f == null || !access.sectorScope().reaches(f.getSectorCode())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Field not found", "FIELD_NOT_FOUND");
        }
        return f;
    }

    static final String CODE = "^[A-Z][A-Z0-9_]{1,39}$";
    static final String KEY = "^[a-z][a-z0-9_]{1,39}$";

    /** CODE_FROM_A_NAME: accents dropped, anything else between letters and digits becomes one _. */
    static String codeFrom(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String code = plain.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (code.isEmpty() || !Character.isLetter(code.charAt(0))) code = "X_" + code;
        if (code.length() < 2) code = code + "_1";
        return code.length() > 40 ? code.substring(0, 40).replaceAll("_+$", "") : code;
    }

    /** {@code base}, else base_2, base_3 ... within {@code max} characters. */
    static String unique(String base, java.util.function.Predicate<String> taken, int max) {
        if (!taken.test(base)) return base;
        for (int i = 2; ; i++) {
            String suffix = "_" + i;
            String candidate = (base.length() + suffix.length() > max ? base.substring(0, max - suffix.length()) : base) + suffix;
            if (!taken.test(candidate)) return candidate;
        }
    }

    /**
     * Saves and flushes; a unique constraint hit by a concurrent request (the check before it passed for both) is the
     * same 409 as the check. The transaction rolls back.
     */
    private void saveUnique(Object entity, String constraint, String message, String code) {
        try {
            cs.save(entity);
            cs.flush();
        } catch (org.hibernate.exception.ConstraintViolationException e) {
            if (e.getConstraintName() != null && e.getConstraintName().contains(constraint)) {
                throw new ApiError(HttpStatus.CONFLICT, message, code);
            }
            throw e;
        }
    }

    private void link(FieldDefinition f, List<AssetCategory> linked) {
        int order = 0;
        for (AssetCategory c : linked) {
            CategoryField link = new CategoryField();
            link.setId(JavaUtils.genId());
            link.setOrganisationId(f.getOrganisationId());
            link.setCategoryId(c.getId());
            link.setFieldId(f.getId());
            link.setSortOrder(order++);
            cs.save(link);
        }
    }

    private List<AssetCategory> categoriesOf(String sector, List<UUID> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        List<AssetCategory> out = new ArrayList<>();
        for (UUID id : new LinkedHashSet<>(ids)) {
            AssetCategory c = category(id);
            if (!c.getSectorCode().equals(sector)) throw categoryNotFound();
            out.add(c);
        }
        return out;
    }

    /** The options of {@code before} that {@code after} no longer has, in their order. */
    static List<String> removedOptions(List<String> before, List<String> after) {
        Set<String> kept = new HashSet<>(after == null ? List.of() : after);
        return (before == null ? List.<String>of() : before).stream().filter(o -> !kept.contains(o)).toList();
    }

    private static FieldRules.Settings settings(FieldType type, List<String> options, JsonNode validation) {
        try {
            return FieldRules.checkSettings(type, options, validation);
        } catch (FieldRules.SettingsException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, e.getMessage(), "FIELD_SETTINGS_INVALID");
        }
    }

    private String requireEnabled(String sectorCode) {
        String sector = sectorCode == null ? "" : sectorCode.trim().toUpperCase(Locale.ROOT);
        boolean enabled = !sector.isEmpty() && OrganisationSector.query(cs.getEm())
                .where(OrganisationSector._sectorCode, sector).andWhereIsNull(OrganisationSector._deletedAt).count() > 0;
        if (!enabled) throw new ApiError(HttpStatus.BAD_REQUEST, "Enable this sector first.", "SECTOR_NOT_ENABLED");
        access.requireSector(sector);
        return sector;
    }

    private AssetCategory category(UUID id) {
        AssetCategory c = AssetCategory.query(cs.getEm()).where(AssetCategory._id, id).andWhereIsNull(AssetCategory._deletedAt).execute();
        if (c == null || !access.sectorScope().reaches(c.getSectorCode())) throw categoryNotFound();
        return c;
    }

    private static ApiError categoryNotFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
    }

    private boolean categoryCodeTaken(String sector, String code) {
        return AssetCategory.query(cs.getEm()).where(AssetCategory._sectorCode, sector).andWhere(AssetCategory._code, code).count() > 0;
    }

    private boolean fieldKeyTaken(String sector, String key) {
        return FieldDefinition.query(cs.getEm()).where(FieldDefinition._sectorCode, sector).andWhere(FieldDefinition._key, key).count() > 0;
    }

    private int nextCategoryOrder(String sector, UUID parentId) {
        var q = AssetCategory.query(cs.getEm()).where(AssetCategory._sectorCode, sector);
        if (parentId == null) q.andWhereIsNull(AssetCategory._parentId);
        else q.andWhere(AssetCategory._parentId, parentId);
        return q.list().stream().mapToInt(AssetCategory::getSortOrder).max().orElse(0) + 10;
    }

    private int nextFieldOrder(String sector) {
        return FieldDefinition.query(cs.getEm()).where(FieldDefinition._sectorCode, sector).list().stream()
                .mapToInt(FieldDefinition::getSortOrder).max().orElse(0) + 10;
    }

    private static String requireText(String value, String message, String code, int max) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, message, code);
        if (v.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return v;
    }

    static void checkVersion(long current, Long sent) {
        if (sent == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (sent != current) {
            throw new ApiError(HttpStatus.CONFLICT, "This was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
    }

    private CategoryService.CategoryView view(AssetCategory c) {
        return new CategoryService.CategoryView(c.getId(), c.getSectorCode(), c.getParentId(), c.getCode(), c.getName(), c.getDepth(),
                c.isHidden(), c.getTemplateCode(), c.getSortOrder(), c.getUsefulLifeMonths(), c.getVersion(), List.of());
    }

    /** 400 {@code USEFUL_LIFE_INVALID} outside 1 to 1200 months; null stays null. */
    static Integer usefulLife(Integer months) {
        if (months == null) return null;
        if (months < 1 || months > 1200) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A useful life is from 1 to 1200 months.", "USEFUL_LIFE_INVALID");
        }
        return months;
    }

    private CategoryService.FieldView fieldView(FieldDefinition f) {
        return categories.fields(f.getSectorCode(), null).stream().filter(v -> v.id().equals(f.getId())).findFirst()
                .orElseThrow();
    }
}
