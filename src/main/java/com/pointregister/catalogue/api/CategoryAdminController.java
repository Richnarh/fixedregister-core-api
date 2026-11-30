package com.pointregister.catalogue.api;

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
