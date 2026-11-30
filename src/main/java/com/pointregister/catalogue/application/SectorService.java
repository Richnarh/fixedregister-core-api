package com.pointregister.catalogue.application;

import com.pointregister.audit.application.AuditService;
import com.pointregister.catalogue.domain.*;
import com.pointregister.config.Auditor;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The sector catalogue ({@code GET /sectors}, public) and the organisation's sectors. Enabling a sector copies its
 * current template into the organisation: the category tree ({@code asset_category}), the fields
 * ({@code field_definition}) and which category each field belongs to ({@code category_field}). From then on the
 * organisation's copy is its own; a later template version does not change it.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class SectorService {
    /** The org_counter that labels category tree nodes (c1, c2, ...). */
    public static final String CATEGORY_LABEL = "category_label";
    static final int MAX_CATEGORY_DEPTH = 4;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;
    private final OrgCounters counters;
    private final AuditService audit;

    public SectorService(CrudService cs, OrgCounters counters, AuditService audit) {
        this.cs = cs;
        this.counters = counters;
        this.audit = audit;
    }

    /** A sector as the sign-up screen lists it; {@code monthlyPrice} null when no price is set yet. */
    public record SectorView(String code, String name, String description, BigDecimal monthlyPrice, String currency,
                             int trialDays, int templateVersion, int categoryCount, int fieldCount) {
    }

    public record TemplateCategoryView(String code, String name, int sortOrder, List<TemplateCategoryView> children) {
    }

    public record TemplateFieldView(String key, String label, FieldType type, boolean required, JsonNode options,
                                    String unit, JsonNode validation, String helpText, List<String> categoryCodes) {
    }

    /** A sector with what its current template sets up: the category tree and the fields. */
    public record SectorDetail(SectorView sector, List<TemplateCategoryView> categories, List<TemplateFieldView> fields) {
    }

    /** {@code status}: TRIAL (until {@code trialEndsAt}), ACTIVE, SUSPENDED or CANCELLED. */
    public record OrganisationSectorView(UUID id, String sectorCode, String name, OrganisationSector.Status status,
                                         OffsetDateTime trialEndsAt, String plan, int templateVersion,
                                         OffsetDateTime enabledAt, long version) {
    }

    public List<SectorView> sectors() {
        List<Sector> sectors = Sector.query(cs.getEm())
                .where(Sector._active, true)
                .andWhereIsNull(Sector._deletedAt)
                .orderByAsc(Sector._sortOrder)
                .list();
        Map<String, SectorTemplate> templates = currentTemplates();
        List<SectorView> out = new ArrayList<>();
        for (Sector s : sectors) {
            SectorTemplate t = templates.get(s.getCode());
            if (t == null) continue; // a sector without a published template is not offered
            out.add(view(s, t));
        }
        return out;
    }

    /** 404 {@code SECTOR_NOT_FOUND} for an unknown or withdrawn sector. */
    public SectorDetail sector(String code) {
        Sector s = activeSector(code).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Sector not found", "SECTOR_NOT_FOUND"));
        SectorTemplate t = currentTemplates().get(s.getCode());
        if (t == null) throw new ApiError(HttpStatus.NOT_FOUND, "Sector not found", "SECTOR_NOT_FOUND");
        List<TemplateCategory> categories = templateCategories(t.getId());
        Map<String, List<TemplateCategory>> byParent = new HashMap<>();
        for (TemplateCategory c : categories) byParent.computeIfAbsent(c.getParentCode(), k -> new ArrayList<>()).add(c);
        List<TemplateFieldView> fields = templateFields(t.getId()).stream()
                .map(f -> new TemplateFieldView(f.getKey(), f.getLabel(), f.getType(), f.isRequired(), json(f.getOptions()),
                        f.getUnit(), json(f.getValidation()), f.getHelpText(), List.copyOf(f.getCategoryCodes())))
                .toList();
        return new SectorDetail(view(s, t), templateTree(byParent, null), fields);
    }

    /** The organisation's sectors, in the catalogue's order. */
    public List<OrganisationSectorView> mine() {
        Map<String, Sector> sectors = new HashMap<>();
        for (Sector s : Sector.query(cs.getEm()).list()) sectors.put(s.getCode(), s);
        Map<UUID, Integer> versions = new HashMap<>();
        for (SectorTemplate t : SectorTemplate.query(cs.getEm()).list()) versions.put(t.getId(), t.getTemplateVersion());
        return OrganisationSector.query(cs.getEm())
                .whereIsNull(OrganisationSector._deletedAt)
                .list().stream()
                .sorted(Comparator.comparingInt(o -> sectors.containsKey(o.getSectorCode()) ? sectors.get(o.getSectorCode()).getSortOrder() : 0))
                .map(o -> new OrganisationSectorView(o.getId(), o.getSectorCode(),
                        sectors.containsKey(o.getSectorCode()) ? sectors.get(o.getSectorCode()).getName() : o.getSectorCode(),
                        o.getStatus(), o.getTrialEndsAt(), o.getPlan(), versions.getOrDefault(o.getTemplateId(), 0),
                        o.getEnabledAt(), o.getVersion()))
                .toList();
    }

    /** The codes of the organisation's sectors. */
    public Set<String> enabledCodes() {
        Set<String> codes = new TreeSet<>();
        for (OrganisationSector o : OrganisationSector.query(cs.getEm()).whereIsNull(OrganisationSector._deletedAt).list()) {
            codes.add(o.getSectorCode());
        }
        return codes;
    }

    /** The codes of the organisation's sectors in use: on trial or active (not suspended or cancelled). */
    public Set<String> activeCodes() {
        Set<String> codes = new TreeSet<>();
        for (OrganisationSector o : OrganisationSector.query(cs.getEm()).whereIsNull(OrganisationSector._deletedAt).list()) {
            if (o.getStatus() == OrganisationSector.Status.TRIAL || o.getStatus() == OrganisationSector.Status.ACTIVE) {
                codes.add(o.getSectorCode());
            }
        }
        return codes;
    }

    /**
     * Enables one or more sectors and sets each up from its current template. 400 {@code SECTOR_UNKNOWN} for a code
     * the catalogue does not offer; 409 {@code SECTOR_ALREADY_ENABLED} when one is already enabled (then none is).
     */
    // rolls back on ApiError too: a 409 from the second sector must not leave the first one half set up
    @Transactional
    public List<OrganisationSectorView> enable(List<String> sectorCodes) {
        UUID organisationId = CurrentUser.organisationId();
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (String c : sectorCodes) {
            if (c != null && !c.isBlank()) codes.add(c.trim().toUpperCase(Locale.ROOT));
        }
        if (codes.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose at least one sector.", "SECTOR_UNKNOWN");
        Map<String, SectorTemplate> templates = currentTemplates();
        List<Sector> sectors = new ArrayList<>();
        for (String code : codes) {
            Sector s = activeSector(code).filter(x -> templates.containsKey(x.getCode()))
                    .orElseThrow(() -> new ApiError(HttpStatus.BAD_REQUEST, "Unknown sector: " + code, "SECTOR_UNKNOWN"));
            sectors.add(s);
        }
        Set<String> enabled = enabledCodes();
        for (String code : codes) {
            if (enabled.contains(code)) {
                throw new ApiError(HttpStatus.CONFLICT, "This sector is already enabled: " + code, "SECTOR_ALREADY_ENABLED");
            }
        }
        for (Sector s : sectors) enableOne(organisationId, s, templates.get(s.getCode()));
        return mine();
    }

    private void enableOne(UUID organisationId, Sector sector, SectorTemplate template) {
        OffsetDateTime now = AppTime.now();
        String by = Auditor.current();
        UUID id = JavaUtils.genId();
        boolean trial = sector.getTrialDays() > 0;
        // ON CONFLICT: a second request enabling the same sector at the same moment gets the 409, not a 500
        int inserted = cs.sql("""
                        INSERT INTO organisation_sector (id, organisation_id, sector_code, template_id, status, trial_ends_at,
                                                         enabled_at, created_at, created_by)
                        VALUES (:id, :org, :sector, :template, :status, :trialEnds, :now, :now, :by)
                        ON CONFLICT (organisation_id, sector_code) DO NOTHING""")
                .param("id", id)
                .param("org", organisationId)
                .param("sector", sector.getCode())
                .param("template", template.getId())
                .param("status", trial ? "TRIAL" : "ACTIVE")
                .param("trialEnds", trial ? now.plusDays(sector.getTrialDays()) : null)
                .param("now", now)
                .param("by", by)
                .update();
        if (inserted == 0) {
            throw new ApiError(HttpStatus.CONFLICT, "This sector is already enabled: " + sector.getCode(), "SECTOR_ALREADY_ENABLED");
        }

        List<TemplateCategory> ordered = parentsFirst(templateCategories(template.getId()));
        Map<String, UUID> categoryIds = new HashMap<>();
        Map<String, String> paths = new HashMap<>();
        if (!ordered.isEmpty()) {
            long label = counters.nextBlock(organisationId, CATEGORY_LABEL, ordered.size());
            for (TemplateCategory c : ordered) {
                UUID categoryId = JavaUtils.genId();
                String own = "c" + label++;
                String path = c.getParentCode() == null ? own : paths.get(c.getParentCode()) + "." + own;
                int depth = path.split("\\.").length;
                if (depth > MAX_CATEGORY_DEPTH) {
                    throw new IllegalStateException("Template " + sector.getCode() + " v" + template.getTemplateVersion()
                            + " nests categories deeper than " + MAX_CATEGORY_DEPTH);
                }
                cs.sql("""
                                INSERT INTO asset_category (id, organisation_id, sector_code, parent_id, label, path, depth, code,
                                                            name, template_code, sort_order, created_at, created_by)
                                VALUES (:id, :org, :sector, :parent, :label, CAST(:path AS ltree), :depth, :code, :name, :code,
                                        :sort, :now, :by)""")
                        .param("id", categoryId)
                        .param("org", organisationId)
                        .param("sector", sector.getCode())
                        .param("parent", c.getParentCode() == null ? null : categoryIds.get(c.getParentCode()))
                        .param("label", own)
                        .param("path", path)
                        .param("depth", depth)
                        .param("code", c.getCode())
                        .param("name", c.getName())
                        .param("sort", c.getSortOrder())
                        .param("now", now)
                        .param("by", by)
                        .update();
                categoryIds.put(c.getCode(), categoryId);
                paths.put(c.getCode(), path);
            }
        }

        List<TemplateField> fields = templateFields(template.getId());
        int links = 0;
        for (TemplateField f : fields) {
            UUID fieldId = JavaUtils.genId();
            cs.sql("""
                            INSERT INTO field_definition (id, organisation_id, sector_code, field_key, label, field_type, required,
                                                          options, unit, validation, help_text, template_key, sort_order,
                                                          created_at, created_by)
                            VALUES (:id, :org, :sector, :key, :label, :type, :required, CAST(:options AS jsonb), :unit,
                                    CAST(:validation AS jsonb), :help, :key, :sort, :now, :by)""")
                    .param("id", fieldId)
                    .param("org", organisationId)
                    .param("sector", sector.getCode())
                    .param("key", f.getKey())
                    .param("label", f.getLabel())
                    .param("type", f.getType().name())
                    .param("required", f.isRequired())
                    .param("options", f.getOptions())
                    .param("unit", f.getUnit())
                    .param("validation", f.getValidation())
                    .param("help", f.getHelpText())
                    .param("sort", f.getSortOrder())
                    .param("now", now)
                    .param("by", by)
                    .update();
            int order = 0;
            for (String code : f.getCategoryCodes()) {
                UUID categoryId = categoryIds.get(code);
                if (categoryId == null) {
                    throw new IllegalStateException("Template field " + f.getKey() + " names unknown category " + code);
                }
                cs.sql("""
                                INSERT INTO category_field (id, organisation_id, category_id, field_id, sort_order, created_at,
                                                            created_by)
                                VALUES (:id, :org, :category, :field, :sort, :now, :by)""")
                        .param("id", JavaUtils.genId())
                        .param("org", organisationId)
                        .param("category", categoryId)
                        .param("field", fieldId)
                        .param("sort", order++)
                        .param("now", now)
                        .param("by", by)
                        .update();
                links++;
            }
        }

        // the rows above are native inserts, which the entity listener does not see: one semantic event instead
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("sectorCode", sector.getCode());
        changes.put("templateVersion", template.getTemplateVersion());
        changes.put("status", trial ? "TRIAL" : "ACTIVE");
        changes.put("categories", ordered.size());
        changes.put("fields", fields.size());
        changes.put("categoryFields", links);
        audit.record(organisationId, CurrentUser.id(), "SECTOR_ENABLED", "organisation_sector", id, changes);
    }

    private Optional<Sector> activeSector(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return Optional.ofNullable(Sector.query(cs.getEm())
                .where(Sector._code, code.trim().toUpperCase(Locale.ROOT))
                .andWhere(Sector._active, true)
                .andWhereIsNull(Sector._deletedAt)
                .execute());
    }

    private Map<String, SectorTemplate> currentTemplates() {
        Map<String, SectorTemplate> out = new HashMap<>();
        for (SectorTemplate t : SectorTemplate.query(cs.getEm())
                .where(SectorTemplate._current, true)
                .andWhereIsNull(SectorTemplate._deletedAt)
                .list()) {
            out.put(t.getSectorCode(), t);
        }
        return out;
    }

    private List<TemplateCategory> templateCategories(UUID templateId) {
        return TemplateCategory.query(cs.getEm())
                .where(TemplateCategory._templateId, templateId)
                .andWhereIsNull(TemplateCategory._deletedAt)
                .orderByAsc(TemplateCategory._sortOrder)
                .thenByAsc(TemplateCategory._name)
                .list();
    }

    private List<TemplateField> templateFields(UUID templateId) {
        return TemplateField.query(cs.getEm())
                .where(TemplateField._templateId, templateId)
                .andWhereIsNull(TemplateField._deletedAt)
                .orderByAsc(TemplateField._sortOrder)
                .list();
    }

    /** The categories with each parent before its children (the template stores them in any order). */
    static List<TemplateCategory> parentsFirst(List<TemplateCategory> categories) {
        Map<String, TemplateCategory> byCode = new HashMap<>();
        for (TemplateCategory c : categories) byCode.put(c.getCode(), c);
        List<TemplateCategory> out = new ArrayList<>();
        Set<String> placed = new HashSet<>();
        for (TemplateCategory c : categories) place(c, byCode, placed, out, new HashSet<>());
        return out;
    }

    private static void place(TemplateCategory c, Map<String, TemplateCategory> byCode, Set<String> placed,
                              List<TemplateCategory> out, Set<String> visiting) {
        if (placed.contains(c.getCode())) return;
        if (!visiting.add(c.getCode())) throw new IllegalStateException("Template categories form a cycle at " + c.getCode());
        if (c.getParentCode() != null) {
            TemplateCategory parent = byCode.get(c.getParentCode());
            if (parent == null) throw new IllegalStateException("Template category " + c.getCode() + " has an unknown parent");
            place(parent, byCode, placed, out, visiting);
        }
        placed.add(c.getCode());
        out.add(c);
    }

    private static List<TemplateCategoryView> templateTree(Map<String, List<TemplateCategory>> byParent, String parent) {
        return byParent.getOrDefault(parent, List.of()).stream()
                .map(c -> new TemplateCategoryView(c.getCode(), c.getName(), c.getSortOrder(), templateTree(byParent, c.getCode())))
                .toList();
    }

    private SectorView view(Sector s, SectorTemplate t) {
        int categories = (int) TemplateCategory.query(cs.getEm()).where(TemplateCategory._templateId, t.getId())
                .andWhereIsNull(TemplateCategory._deletedAt).count();
        int fields = (int) TemplateField.query(cs.getEm()).where(TemplateField._templateId, t.getId())
                .andWhereIsNull(TemplateField._deletedAt).count();
        return new SectorView(s.getCode(), s.getName(), s.getDescription(), s.getMonthlyPrice(), s.getCurrency(),
                s.getTrialDays(), t.getTemplateVersion(), categories, fields);
    }

    static JsonNode json(String value) {
        return JSON.readTree(value == null ? "null" : value);
    }
}
