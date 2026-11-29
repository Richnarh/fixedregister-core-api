package com.fixedregister.catalogue.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** Links a field to a category: it applies there and to the categories below. */
@Entity
@Table(name = "category_field")
public class CategoryField extends OrganisationRecord {
    public static final String _categoryId = "categoryId";
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    public static final String _fieldId = "fieldId";
    @Column(name = "field_id", nullable = false)
    private UUID fieldId;

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public UUID getFieldId() {
        return fieldId;
    }

    public void setFieldId(UUID fieldId) {
        this.fieldId = fieldId;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public static QueryBuilder<CategoryField> query(EntityManager em) {
        return new QueryBuilder<>(em, CategoryField.class);
    }
}
