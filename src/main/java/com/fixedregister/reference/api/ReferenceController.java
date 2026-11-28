package com.fixedregister.reference.api;

import com.fixedregister.reference.application.ReferenceService;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@NullMarked
@Tag(name = "Reference data")
public class ReferenceController {
    private final ReferenceService referenceService;

    public ReferenceController(ReferenceService referenceService) {
        this.referenceService = referenceService;
    }

    @GetMapping("/reference/regions")
    @Operation(summary = "The 16 regions of Ghana (public)")
    public ResponseEntity<ApiResponse<List<ReferenceService.RegionView>>> regions() {
        return ResponseEntity.ok(ApiResponse.success("Regions retrieved successfully", HttpStatus.OK, referenceService.regions()));
    }

    @GetMapping("/roles")
    @Operation(summary = "Roles and their permissions")
    public ResponseEntity<ApiResponse<List<ReferenceService.RoleView>>> roles() {
        return ResponseEntity.ok(ApiResponse.success("Roles retrieved successfully", HttpStatus.OK, referenceService.roles()));
    }
}
