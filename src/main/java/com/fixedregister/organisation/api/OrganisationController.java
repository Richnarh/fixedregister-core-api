package com.fixedregister.organisation.api;

import com.fixedregister.organisation.application.OrganisationService;
import com.fixedregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The token's organisation: there is no organisation id in the path. */
@RestController
@NullMarked
@Tag(name = "Organisation")
@RequestMapping("/organisation")
public class OrganisationController {
    private final OrganisationService organisationService;

    public OrganisationController(OrganisationService organisationService) {
        this.organisationService = organisationService;
    }

    @GetMapping
    @PreAuthorize("@access.can('ORG_VIEW')")
    @Operation(summary = "Organisation details")
    public ResponseEntity<ApiResponse<OrganisationDTO>> get() {
        return ResponseEntity.ok(ApiResponse.success("Organisation retrieved successfully", HttpStatus.OK, organisationService.current()));
    }

    @PutMapping("/security-policy")
    @PreAuthorize("@access.can('SECURITY_POLICY_MANAGE')")
    @Operation(summary = "Who must use two-factor authentication: NONE, ADMINS or EVERYONE (needs a recent sign-in)")
    public ResponseEntity<ApiResponse<OrganisationDTO>> securityPolicy(@Valid @RequestBody OrganisationDTO.SecurityPolicyRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Security policy saved", HttpStatus.OK,
                organisationService.updateSecurityPolicy(request.mfaPolicy(), request.version())));
    }

    @PatchMapping
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Update organisation details (send the version read)")
    public ResponseEntity<ApiResponse<OrganisationDTO>> update(@Valid @RequestBody OrganisationDTO dto) {
        return ResponseEntity.ok(ApiResponse.success("Organisation updated successfully", HttpStatus.OK, organisationService.update(dto)));
    }
}
