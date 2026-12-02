package com.pointregister.geo.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.util.UUID;

/** A drawn place on the map: a land parcel, a site, a tower, an outlet or a zone, as a GeoJSON point or polygon (V61). */
@Entity
@Table(name = "map_feature")
public class MapFeature extends OrganisationRecord {
    public enum Kind { PARCEL, SITE, TOWER, OUTLET, ZONE, OTHER }

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _locationId = "locationId";
    @Column(name = "location_id")
    private UUID locationId;

    public static final String _geometry = "geometry";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "geometry", columnDefinition = "jsonb", nullable = false)
    private String geometry;

    public static final String _minLat = "minLat";
    @Column(name = "min_lat", nullable = false)
    private BigDecimal minLat;

    public static final String _minLng = "minLng";
    @Column(name = "min_lng", nullable = false)
    private BigDecimal minLng;

    public static final String _maxLat = "maxLat";
    @Column(name = "max_lat", nullable = false)
    private BigDecimal maxLat;

    public static final String _maxLng = "maxLng";
    @Column(name = "max_lng", nullable = false)
    private BigDecimal maxLng;

    public static final String _centreLat = "centreLat";
    @Column(name = "centre_lat", nullable = false)
    private BigDecimal centreLat;

    public static final String _centreLng = "centreLng";
    @Column(name = "centre_lng", nullable = false)
    private BigDecimal centreLng;

    public static final String _areaM2 = "areaM2";
    @Column(name = "area_m2")
    private BigDecimal areaM2;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public String getGeometry() {
        return geometry;
    }

    public void setGeometry(String geometry) {
        this.geometry = geometry;
    }

    public BigDecimal getMinLat() {
        return minLat;
    }

    public void setMinLat(BigDecimal minLat) {
        this.minLat = minLat;
    }

    public BigDecimal getMinLng() {
        return minLng;
    }

    public void setMinLng(BigDecimal minLng) {
        this.minLng = minLng;
    }

    public BigDecimal getMaxLat() {
        return maxLat;
    }

    public void setMaxLat(BigDecimal maxLat) {
        this.maxLat = maxLat;
    }

    public BigDecimal getMaxLng() {
        return maxLng;
    }

    public void setMaxLng(BigDecimal maxLng) {
        this.maxLng = maxLng;
    }

    public BigDecimal getCentreLat() {
        return centreLat;
    }

    public void setCentreLat(BigDecimal centreLat) {
        this.centreLat = centreLat;
    }

    public BigDecimal getCentreLng() {
        return centreLng;
    }

    public void setCentreLng(BigDecimal centreLng) {
        this.centreLng = centreLng;
    }

    public BigDecimal getAreaM2() {
        return areaM2;
    }

    public void setAreaM2(BigDecimal areaM2) {
        this.areaM2 = areaM2;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<MapFeature> query(EntityManager em) {
        return new QueryBuilder<>(em, MapFeature.class);
    }
}
