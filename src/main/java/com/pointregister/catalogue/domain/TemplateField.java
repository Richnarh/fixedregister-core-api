package com.pointregister.catalogue.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.UUID;

/** A field of a template. {@code categoryCodes} empty: it applies to every category of the sector. */
@Entity
@Table(name = "template_field")
public class TemplateField extends BaseModel {
    public static final String _templateId = "templateId";
    @Column(name = "template_id", nullable = false)
    private UUID templateId;

    public static final String _key = "key";
    @Column(name = "field_key", nullable = false)
    private String key;

    public static final String _label = "label";
    @Column(name = "label", nullable = false)
    private String label;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "field_type", nullable = false)
    private FieldType type;

    public static final String _required = "required";
    @Column(name = "required", nullable = false)
    private boolean required;

    /** A DATE the organisation's reminders follow from the start (V57). */
    @Column(name = "tracked", nullable = false)
    private boolean tracked;

    public static final String _options = "options";
    @Column(name = "options", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String options = "[]";

    public static final String _unit = "unit";
    @Column(name = "unit")
    private String unit;

    public static final String _validation = "validation";
    @Column(name = "validation", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String validation = "{}";

    public static final String _helpText = "helpText";
    @Column(name = "help_text")
    private String helpText;

    public static final String _categoryCodes = "categoryCodes";
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "category_codes", nullable = false, columnDefinition = "text[]")
    private List<String> categoryCodes = new java.util.ArrayList<>();

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public UUID getTemplateId() {
        return templateId;
    }

    public void setTemplateId(UUID templateId) {
        this.templateId = templateId;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public FieldType getType() {
        return type;
    }

    public void setType(FieldType type) {
        this.type = type;
    }

    public boolean isTracked() {
        return tracked;
    }

    public void setTracked(boolean tracked) {
        this.tracked = tracked;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public String getOptions() {
        return options;
    }

    public void setOptions(String options) {
        this.options = options;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getValidation() {
        return validation;
    }

    public void setValidation(String validation) {
        this.validation = validation;
    }

    public String getHelpText() {
        return helpText;
    }

    public void setHelpText(String helpText) {
        this.helpText = helpText;
    }

    public List<String> getCategoryCodes() {
        return categoryCodes;
    }

    public void setCategoryCodes(List<String> categoryCodes) {
        this.categoryCodes = categoryCodes;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public static QueryBuilder<TemplateField> query(EntityManager em) {
        return new QueryBuilder<>(em, TemplateField.class);
    }
}
