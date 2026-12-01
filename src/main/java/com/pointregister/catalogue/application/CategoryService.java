package com.pointregister.catalogue.application;

import com.pointregister.catalogue.domain.AssetCategory;
import com.pointregister.catalogue.domain.CategoryField;
import com.pointregister.catalogue.domain.FieldDefinition;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.QueryBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.*;

/**
 * The organisation's category trees and fields, one per enabled sector (set up from the sector's template). A field
 * linked to categories applies to them and the categories below; a field linked to none applies to the whole sector.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class CategoryService {
    private final CrudService cs;
    private final com.pointregister.access.application.AccessService access;

    public CategoryService(CrudService cs, com.pointregister.access.application.AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    /** {@code templateCode} null for the organisation's own categories. */
    public record CategoryView(UUID id, String sectorCode, UUID parentId, String code, String name, int depth,
                               boolean hidden, String templateCode, int sortOrder, Integer usefulLifeMonths, long version,
                               List<CategoryView> children) {
    }

    /** {@code categoryIds} empty: the field applies to every category of its sector. */
    public record FieldView(UUID id, String sectorCode, String key, String label, FieldType type, boolean required,
                            JsonNode options, String unit, JsonNode validation, String helpText, String templateKey,
                            boolean hidden, int sortOrder, List<UUID> categoryIds, long version) {
    }

    /** The category trees, of one sector or (sector null) of all; hidden categories included and flagged. */
    public List<CategoryView> tree(String sectorCode) {
        List<AssetCategory> all = categories(sectorCode);
        Map<UUID, List<AssetCategory>> byParent = new HashMap<>();
        for (AssetCategory c : all) byParent.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c);
        return children(byParent, null);
    }

    /**
     * The fields of one sector or (sector null) of all. With {@code categoryId}: only those that apply to that
     * category (sector-wide fields and those linked to it or a category above it); 404 {@code CATEGORY_NOT_FOUND}
     * for a category the organisation does not have.
     */
    public List<FieldView> fields(String sectorCode, UUID categoryId) {
        return fields(sectorCode, categoryId, true);
    }

    /**
     * The fields of a category for a record the server writes on the organisation's behalf (an asset received through
     * a transfer, mapped by whoever accepted it): no sector reach check on the person whose action triggered it.
     * 404 {@code CATEGORY_NOT_FOUND} when the category is gone.
     */
    public List<FieldView> fieldsForRecord(UUID categoryId) {
        return fields(null, java.util.Objects.requireNonNull(categoryId), false);
    }

    private List<FieldView> fields(String sectorCode, UUID categoryId, boolean reach) {
        String sector = normalise(sectorCode);
        Set<UUID> lineage = null;
        if (categoryId != null) {
            AssetCategory category = AssetCategory.query(cs.getEm())
                    .where(AssetCategory._id, categoryId)
                    .andWhereIsNull(AssetCategory._deletedAt)
                    .execute();
            if (category == null || (sector != null && !sector.equals(category.getSectorCode()))
                    || (reach && !access.sectorScope().reaches(category.getSectorCode()))) {
                throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
            }
            sector = category.getSectorCode();
            lineage = lineage(category);
        }
        QueryBuilder<FieldDefinition> q = FieldDefinition.query(cs.getEm()).whereIsNull(FieldDefinition._deletedAt);
        if (sector != null) q.andWhere(FieldDefinition._sectorCode, sector);
        // a member limited to some sectors sees only theirs
        var scope = access.sectorScope();
        if (reach && !scope.all()) q.andWhereIn(FieldDefinition._sectorCode, scope.codes().isEmpty() ? List.of("") : scope.codes());
        List<FieldDefinition> fields = q.orderByAsc(FieldDefinition._sectorCode).thenByAsc(FieldDefinition._sortOrder).list();

        Map<UUID, List<UUID>> links = new HashMap<>();
        if (!fields.isEmpty()) {
            for (CategoryField link : CategoryField.query(cs.getEm())
                    .whereIn(CategoryField._fieldId, fields.stream().map(FieldDefinition::getId).toList())
                    .andWhereIsNull(CategoryField._deletedAt)
                    .orderByAsc(CategoryField._sortOrder)
                    .list()) {
                links.computeIfAbsent(link.getFieldId(), k -> new ArrayList<>()).add(link.getCategoryId());
            }
        }
        List<FieldView> out = new ArrayList<>();
        for (FieldDefinition f : fields) {
            List<UUID> categories = links.getOrDefault(f.getId(), List.of());
            if (lineage != null && !categories.isEmpty() && categories.stream().noneMatch(lineage::contains)) continue;
            out.add(new FieldView(f.getId(), f.getSectorCode(), f.getKey(), f.getLabel(), f.getType(), f.isRequired(),
                    SectorService.json(f.getOptions()), f.getUnit(), SectorService.json(f.getValidation()), f.getHelpText(),
                    f.getTemplateKey(), f.isHidden(), f.getSortOrder(), List.copyOf(categories), f.getVersion()));
        }
        return out;
    }

    /** The category and the categories above it, from its ltree path of labels. */
    private Set<UUID> lineage(AssetCategory category) {
        List<String> labels = List.of(category.getPath().split("\\."));
        Set<UUID> ids = new HashSet<>();
        for (AssetCategory c : AssetCategory.query(cs.getEm()).whereIn(AssetCategory._label, labels).list()) ids.add(c.getId());
        return ids;
    }

    private List<AssetCategory> categories(String sectorCode) {
        String sector = normalise(sectorCode);
        QueryBuilder<AssetCategory> q = AssetCategory.query(cs.getEm()).whereIsNull(AssetCategory._deletedAt);
        if (sector != null) q.andWhere(AssetCategory._sectorCode, sector);
        var scope = access.sectorScope();
        if (!scope.all()) q.andWhereIn(AssetCategory._sectorCode, scope.codes().isEmpty() ? List.of("") : scope.codes());
        return q.orderByAsc(AssetCategory._sortOrder).thenByAsc(AssetCategory._name).list();
    }

    private static List<CategoryView> children(Map<UUID, List<AssetCategory>> byParent, UUID parent) {
        return byParent.getOrDefault(parent, List.of()).stream()
                .map(c -> new CategoryView(c.getId(), c.getSectorCode(), c.getParentId(), c.getCode(), c.getName(), c.getDepth(),
                        c.isHidden(), c.getTemplateCode(), c.getSortOrder(), c.getUsefulLifeMonths(), c.getVersion(),
                        children(byParent, c.getId())))
                .toList();
    }

    private static String normalise(String sectorCode) {
        return sectorCode == null || sectorCode.isBlank() ? null : sectorCode.trim().toUpperCase(Locale.ROOT);
    }
}
