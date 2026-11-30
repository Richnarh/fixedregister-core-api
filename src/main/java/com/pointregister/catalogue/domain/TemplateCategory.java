package com.pointregister.catalogue.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A category of a template; {@code parentCode} names its parent in the same template. */
@Entity
@Table(name = "template_category")
public class TemplateCategory extends BaseModel {
    public static final String _templateId = "templateId";
    @Column(name = "template_id", nullable = false)
    private UUID templateId;

    public static final String _code = "code";
    @Column(name = "code", nullable = false)
    private String code;

    public static final String _parentCode = "parentCode";
    @Column(name = "parent_code")
    private String parentCode;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public UUID getTemplateId() {
        return templateId;
    }

    public void setTemplateId(UUID templateId) {
        this.templateId = templateId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getParentCode() {
        return parentCode;
    }

    public void setParentCode(String parentCode) {
        this.parentCode = parentCode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public static QueryBuilder<TemplateCategory> query(EntityManager em) {
        return new QueryBuilder<>(em, TemplateCategory.class);
    }
}
