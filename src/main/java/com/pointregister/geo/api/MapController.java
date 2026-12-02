package com.pointregister.geo.api;

import com.pointregister.geo.application.GeoService;
import com.pointregister.geo.domain.MapFeature;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** The map: branches, locations and assets at their positions, and drawn features (parcels, sites, towers, outlets, zones). */
@RestController
@NullMarked
@Tag(name = "Map")
public class MapController {
    private final GeoService geo;

    public MapController(GeoService geo) {
        this.geo = geo;
    }

    @GetMapping("/map")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "A GeoJSON FeatureCollection of the viewport (?bbox=minLng,minLat,maxLng,maxLat&layers=branches,locations,assets,features"
            + "&branchId=&sector=); truncated names the layers cut at 5,000")
    public ResponseEntity<ApiResponse<GeoService.MapView>> map(@RequestParam(required = false) @Nullable String bbox,
                                                              @RequestParam(required = false) @Nullable String layers,
                                                              @RequestParam(required = false) @Nullable UUID branchId,
                                                              @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Map retrieved successfully", HttpStatus.OK, geo.map(bbox, layers, branchId, sector)));
    }

    @GetMapping("/assets/{id}/position")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The asset's last known position (null when it has none)")
    public ResponseEntity<ApiResponse<GeoService.@Nullable PositionView>> position(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Position retrieved successfully", HttpStatus.OK, geo.position(id)));
    }

    @PutMapping("/assets/{id}/position")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Set where the asset is {lat, lng, accuracyM?}")
    public ResponseEntity<ApiResponse<GeoService.PositionView>> setPosition(@PathVariable UUID id, @RequestBody GeoService.PositionIn request) {
        return ResponseEntity.ok(ApiResponse.success("Position saved", HttpStatus.OK, geo.setPosition(id, request)));
    }

    @DeleteMapping("/assets/{id}/position")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Forget the asset's position")
    public ResponseEntity<ApiResponse<Void>> clearPosition(@PathVariable UUID id) {
        geo.clearPosition(id);
        return ResponseEntity.ok(ApiResponse.success("Position removed", HttpStatus.OK, null));
    }

    @GetMapping("/map/features")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Drawn features in reach, by name (?bbox=&kind=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<List<GeoService.FeatureView>>> features(@RequestParam(required = false) @Nullable String bbox,
                                                                             @RequestParam(required = false) MapFeature.@Nullable Kind kind,
                                                                             @RequestParam(required = false) @Nullable UUID branchId,
                                                                             @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Features retrieved successfully", HttpStatus.OK, geo.features(bbox, kind, branchId, sector)));
    }

    @GetMapping("/map/features/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One feature")
    public ResponseEntity<ApiResponse<GeoService.FeatureView>> feature(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Feature retrieved successfully", HttpStatus.OK, geo.feature(id)));
    }

    @PostMapping("/map/features")
    @PreAuthorize("@access.can('MAP_MANAGE')")
    @Operation(summary = "Draw a feature {kind, name, branchId, geometry (GeoJSON Point or Polygon), reference?, sectorCode?, assetId?, locationId?, note?}")
    public ResponseEntity<ApiResponse<GeoService.FeatureView>> create(@RequestBody GeoService.FeatureIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Feature created", HttpStatus.CREATED, geo.create(request)));
    }

    @PatchMapping("/map/features/{id}")
    @PreAuthorize("@access.can('MAP_MANAGE')")
    @Operation(summary = "Change a feature {version, ...; clearAsset, clearLocation}")
    public ResponseEntity<ApiResponse<GeoService.FeatureView>> update(@PathVariable UUID id, @RequestBody GeoService.FeatureIn request) {
        return ResponseEntity.ok(ApiResponse.success("Feature updated", HttpStatus.OK, geo.update(id, request)));
    }

    @DeleteMapping("/map/features/{id}")
    @PreAuthorize("@access.can('MAP_MANAGE')")
    @Operation(summary = "Remove a feature")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id) {
        geo.delete(id);
        return ResponseEntity.ok(ApiResponse.success("Feature removed", HttpStatus.OK, null));
    }
}
