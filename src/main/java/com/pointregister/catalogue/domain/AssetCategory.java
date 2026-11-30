package com.pointregister.catalogue.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A node of the organisation's category tree of one sector. {@code path} is an ltree of labels (c1.c7), depth at most 4. */
@Entity
@Table(name = "asset_category")
public class AssetCategory extends OrganisationRecord {
    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _parentId = "parentId";
    @Column(name = "parent_id")
    private UUID parentId;

    public static final String _label = "label";
    @Column(name = "label", nullable = false, updatable = false)
    private String label;

    public static final String _path = "path";
    @Column(name = "path", nullable = false, columnDefinition = "ltree")
    @ColumnTransformer(write = "?::ltree")
    private String path;

    public static final String _depth = "depth";
    @Column(name = "depth", nullable = false)
    private int depth;

    public static final String _code = "code";
    @Column(name = "code", nullable = false)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _templateCode = "templateCode";
    @Column(name = "template_code")
    private String templateCode;

    public static final String _hidden = "hidden";
    @Column(name = "hidden", nullable = false)
    private boolean hidden;

    /** The useful life of its assets, in months (an asset may set its own); null when not known. */
    @Column(name = "useful_life_months")
    private Integer usefulLifeMonths;

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getParentId() {
        return parentId;
    }

    public void setParentId(UUID parentId) {
        this.parentId = parentId;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int depth) {
        this.depth = depth;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTemplateCode() {
        return templateCode;
    }

    public void setTemplateCode(String templateCode) {
        this.templateCode = templateCode;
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

    public Integer getUsefulLifeMonths() {
        return usefulLifeMonths;
    }

    public void setUsefulLifeMonths(Integer usefulLifeMonths) {
        this.usefulLifeMonths = usefulLifeMonths;
    }

    public static QueryBuilder<AssetCategory> query(EntityManager em) {
        return new QueryBuilder<>(em, AssetCategory.class);
    }
}
