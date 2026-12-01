package com.pointregister.catalogue.api;

import com.pointregister.catalogue.application.CatalogueDeleteRules;
import com.pointregister.catalogue.application.CategoryAdminService;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Adding and changing the organisation's categories and fields (CATEGORY_MANAGE). */
@RestController
@NullMarked
@Tag(name = "Sectors and categories")
public class CategoryAdminController {
    private final CategoryAdminService admin;

    public CategoryAdminController(CategoryAdminService admin) {
        this.admin = admin;
    }

    @PostMapping("/categories")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Add a category to a sector's tree (under parentId, or at the top)")
    public ResponseEntity<ApiResponse<CategoryService.CategoryView>> create(@RequestBody CategoryAdminService.NewCategory request) {
        return new ResponseEntity<>(ApiResponse.success("Category created", HttpStatus.CREATED, admin.createCategory(request)),
                HttpStatus.CREATED);
    }

    @PatchMapping("/categories/{id}")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Rename, hide or reorder a category (send the version read)")
    public ResponseEntity<ApiResponse<CategoryService.CategoryView>> update(@PathVariable UUID id,
                                                                            @RequestBody CategoryAdminService.CategoryChange request) {
        return ResponseEntity.ok(ApiResponse.success("Category updated", HttpStatus.OK, admin.updateCategory(id, request)));
    }

    @GetMapping("/categories/{id}/delete-check")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Whether the category may be deleted (never used, not the template's), else why: archive it instead")
    public ResponseEntity<ApiResponse<CatalogueDeleteRules.DeleteCheck>> categoryDeleteCheck(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Checked", HttpStatus.OK, admin.categoryDeleteCheck(id)));
    }

    @DeleteMapping("/categories/{id}")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Delete a category never used, for good (send the version read and confirmName: the category's name)")
    public ResponseEntity<ApiResponse<Void>> deleteCategory(@PathVariable UUID id, @RequestBody CategoryAdminService.Removal request) {
        admin.deleteCategory(id, request);
        return ResponseEntity.ok(ApiResponse.success("Category deleted", HttpStatus.OK, null));
    }

    @GetMapping("/fields/{id}/delete-check")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Whether the field may be deleted (no value ever, not the template's), else why: hide it instead")
    public ResponseEntity<ApiResponse<CatalogueDeleteRules.DeleteCheck>> fieldDeleteCheck(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Checked", HttpStatus.OK, admin.fieldDeleteCheck(id)));
    }

    @DeleteMapping("/fields/{id}")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Delete a field never used, for good (send the version read and confirmName: the field's label)")
    public ResponseEntity<ApiResponse<Void>> deleteField(@PathVariable UUID id, @RequestBody CategoryAdminService.Removal request) {
        admin.deleteField(id, request);
        return ResponseEntity.ok(ApiResponse.success("Field deleted", HttpStatus.OK, null));
    }

    @PostMapping("/fields")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Add a custom field to a sector; categoryIds empty for every category")
    public ResponseEntity<ApiResponse<CategoryService.FieldView>> createField(@RequestBody CategoryAdminService.NewField request) {
        return new ResponseEntity<>(ApiResponse.success("Field created", HttpStatus.CREATED, admin.createField(request)),
                HttpStatus.CREATED);
    }

    @PatchMapping("/fields/{id}")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Change a field's label, required flag, options, settings, order, categories or hide it "
            + "(key and type never change; send the version read)")
    public ResponseEntity<ApiResponse<CategoryService.FieldView>> updateField(@PathVariable UUID id,
                                                                              @RequestBody CategoryAdminService.FieldChange request) {
        return ResponseEntity.ok(ApiResponse.success("Field updated", HttpStatus.OK, admin.updateField(id, request)));
    }
}
