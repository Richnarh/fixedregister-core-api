package com.pointregister.catalogue.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A field of the organisation in one sector: copied from the template ({@code templateKey}) or its own. */
@Entity
@Table(name = "field_definition")
public class FieldDefinition extends OrganisationRecord {
    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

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

    public static final String _templateKey = "templateKey";
    @Column(name = "template_key")
    private String templateKey;

    public static final String _hidden = "hidden";
    @Column(name = "hidden", nullable = false)
    private boolean hidden;

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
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

    public String getTemplateKey() {
        return templateKey;
    }

    public void setTemplateKey(String templateKey) {
        this.templateKey = templateKey;
    }

    public boolean isHidden() {
        return hidden;
    }

    public void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public static QueryBuilder<FieldDefinition> query(EntityManager em) {
        return new QueryBuilder<>(em, FieldDefinition.class);
    }
}
