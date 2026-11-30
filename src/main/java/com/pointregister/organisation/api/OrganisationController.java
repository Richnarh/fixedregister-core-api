package com.pointregister.organisation.api;

import com.pointregister.organisation.application.OrganisationService;
import com.pointregister.utils.ApiResponse;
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
    private final com.pointregister.organisation.application.OrganisationFilesService files;

    public OrganisationController(OrganisationService organisationService,
                                  com.pointregister.organisation.application.OrganisationFilesService files) {
        this.organisationService = organisationService;
        this.files = files;
    }

    @GetMapping
    @PreAuthorize("@access.can('ORG_VIEW')")
    @Operation(summary = "Organisation details")
    public ResponseEntity<ApiResponse<OrganisationDTO>> get() {
        return ResponseEntity.ok(ApiResponse.success("Organisation retrieved successfully", HttpStatus.OK, organisationService.current()));
    }

    @PostMapping("/logo-upload")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "A pre-signed upload for the logo (PNG or JPG, at most 2 MB); confirm it with PUT /organisation/logo")
    public ResponseEntity<ApiResponse<com.pointregister.storage.Uploads.Ticket>> logoUpload(@Valid @RequestBody OrganisationDTO.UploadRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Upload the logo to the URL", HttpStatus.OK,
                files.logoTicket(request.contentType(), request.size())));
    }

    @PutMapping("/logo")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Use an uploaded logo")
    public ResponseEntity<ApiResponse<OrganisationDTO>> setLogo(@Valid @RequestBody OrganisationDTO.UploadedKey request) {
        return ResponseEntity.ok(ApiResponse.success("Logo saved", HttpStatus.OK,
                organisationService.toDto(files.setLogo(request.key()))));
    }

    @DeleteMapping("/logo")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Remove the logo")
    public ResponseEntity<ApiResponse<OrganisationDTO>> removeLogo() {
        return ResponseEntity.ok(ApiResponse.success("Logo removed", HttpStatus.OK, organisationService.toDto(files.removeLogo())));
    }

    @PostMapping("/verification/upload")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "A pre-signed upload for a verification document (PDF, PNG or JPG, at most 10 MB)")
    public ResponseEntity<ApiResponse<com.pointregister.storage.Uploads.Ticket>> documentUpload(@Valid @RequestBody OrganisationDTO.UploadRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Upload the document to the URL", HttpStatus.OK,
                files.documentTicket(request.contentType(), request.size())));
    }

    @PostMapping("/verification")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Submit uploaded documents for verification (the status becomes PENDING)")
    public ResponseEntity<ApiResponse<com.pointregister.organisation.application.OrganisationFilesService.VerificationView>> submitVerification(
            @Valid @RequestBody OrganisationDTO.VerificationRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Documents submitted for review", HttpStatus.OK, files.submit(request.documents())));
    }

    @GetMapping("/verification")
    @PreAuthorize("@access.can('ORG_MANAGE')")
    @Operation(summary = "Verification status and submitted documents")
    public ResponseEntity<ApiResponse<com.pointregister.organisation.application.OrganisationFilesService.VerificationView>> verification() {
        return ResponseEntity.ok(ApiResponse.success("Verification retrieved", HttpStatus.OK, files.verification()));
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
