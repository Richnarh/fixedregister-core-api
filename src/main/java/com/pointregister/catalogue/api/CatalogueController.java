package com.pointregister.catalogue.api;

import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.application.SectorService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** The sector catalogue, the organisation's sectors, and its categories and fields. */
@RestController
@NullMarked
@Tag(name = "Sectors and categories")
public class CatalogueController {
    private final SectorService sectors;
    private final CategoryService categories;

    public CatalogueController(SectorService sectors, CategoryService categories) {
        this.sectors = sectors;
        this.categories = categories;
    }

    @GetMapping("/sectors")
    @Operation(summary = "The sectors on offer, with price and trial (public: the sign-up screen lists them)")
    public ResponseEntity<ApiResponse<List<SectorService.SectorView>>> sectors() {
        return ResponseEntity.ok(ApiResponse.success("Sectors retrieved successfully", HttpStatus.OK, sectors.sectors()));
    }

    @GetMapping("/sectors/{code}")
    @Operation(summary = "A sector with the categories and fields its template sets up (public)")
    public ResponseEntity<ApiResponse<SectorService.SectorDetail>> sector(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success("Sector retrieved successfully", HttpStatus.OK, sectors.sector(code)));
    }

    @GetMapping("/organisation/sectors")
    @PreAuthorize("@access.can('ORG_VIEW')")
    @Operation(summary = "The organisation's sectors")
    public ResponseEntity<ApiResponse<List<SectorService.OrganisationSectorView>>> mine() {
        return ResponseEntity.ok(ApiResponse.success("Sectors retrieved successfully", HttpStatus.OK, sectors.mine()));
    }

    @PostMapping("/organisation/sectors")
    @PreAuthorize("@access.can('SECTOR_MANAGE')")
    @Operation(summary = "Enable one or more sectors; each is set up with its template's categories and fields")
    public ResponseEntity<ApiResponse<List<SectorService.OrganisationSectorView>>> enable(@Valid @RequestBody EnableSectorsRequest request) {
        return new ResponseEntity<>(ApiResponse.success("Sectors enabled", HttpStatus.CREATED, sectors.enable(request.sectorCodes())),
                HttpStatus.CREATED);
    }

    @GetMapping("/categories")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The category trees, of one sector (?sector=EDUCATION) or of all")
    public ResponseEntity<ApiResponse<List<CategoryService.CategoryView>>> categories(@RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Categories retrieved successfully", HttpStatus.OK, categories.tree(sector)));
    }

    @GetMapping("/fields")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The fields, of one sector or of all; ?categoryId= gives the ones an asset of that category has")
    public ResponseEntity<ApiResponse<List<CategoryService.FieldView>>> fields(@RequestParam(required = false) @Nullable String sector,
                                                                              @RequestParam(required = false) @Nullable UUID categoryId) {
        return ResponseEntity.ok(ApiResponse.success("Fields retrieved successfully", HttpStatus.OK, categories.fields(sector, categoryId)));
    }
}
