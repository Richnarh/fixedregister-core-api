package com.pointregister.realestate.api;

import com.pointregister.identity.application.RateLimiter;
import com.pointregister.maintenance.application.FaultRules;
import com.pointregister.realestate.application.RealEstateService;
import com.pointregister.realestate.domain.ReDocument;
import com.pointregister.realestate.domain.ReLease;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * The Real Estate and Facilities pack: the property tree and its leases (PROPERTY_TREE), the tenant fault page
 * (TENANT_FAULTS) and the document vault (DOCUMENT_VAULT). Each part answers 404 FEATURE_NOT_ENABLED to an
 * organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Real estate")
public class RealEstateController {
    private final RealEstateService estate;
    private final RateLimiter limiter;
    private final int reportsPerUnitPerDay;
    private final int reportsPerAddressPerHour;
    private final int viewsPerAddressPerMinute;

    public RealEstateController(RealEstateService estate, RateLimiter limiter,
                                @Value("${maintenance.public-faults.per-asset-per-day:5}") int reportsPerUnitPerDay,
                                @Value("${maintenance.public-faults.per-address-per-hour:10}") int reportsPerAddressPerHour,
                                @Value("${maintenance.public-faults.views-per-address-per-minute:60}") int viewsPerAddressPerMinute) {
        this.estate = estate;
        this.limiter = limiter;
        this.reportsPerUnitPerDay = reportsPerUnitPerDay;
        this.reportsPerAddressPerHour = reportsPerAddressPerHour;
        this.viewsPerAddressPerMinute = viewsPerAddressPerMinute;
    }

    // ---- the property tree and leases

    @GetMapping("/real-estate/tree")
    @PreAuthorize("@access.can('PROPERTY_VIEW')")
    @Operation(summary = "The property tree (?branchId=): property > block > floor > unit, each with units, let, vacant, monthly rent rolled up, "
            + "its own assets, documents and open faults, and a unit's active lease")
    public ResponseEntity<ApiResponse<List<RealEstateService.Node>>> tree(@RequestParam(required = false) @Nullable UUID branchId) {
        return ResponseEntity.ok(ApiResponse.success("Property tree retrieved successfully", HttpStatus.OK, estate.tree(branchId)));
    }

    @GetMapping("/real-estate/leases")
    @PreAuthorize("@access.can('PROPERTY_VIEW')")
    @Operation(summary = "Leases in reach (?status=ACTIVE|ENDED&branchId=&endingWithin=days), soonest ending first; state CURRENT, ENDING (60 days), OVERDUE, ENDED")
    public ResponseEntity<ApiResponse<List<RealEstateService.LeaseView>>> leases(@RequestParam(required = false) ReLease.@Nullable Status status,
                                                                                @RequestParam(required = false) @Nullable UUID branchId,
                                                                                @RequestParam(required = false) @Nullable Integer endingWithin) {
        return ResponseEntity.ok(ApiResponse.success("Leases retrieved successfully", HttpStatus.OK, estate.leases(status, branchId, endingWithin)));
    }

    @GetMapping("/real-estate/leases/{id}")
    @PreAuthorize("@access.can('PROPERTY_VIEW')")
    @Operation(summary = "A lease")
    public ResponseEntity<ApiResponse<RealEstateService.LeaseView>> lease(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Lease retrieved successfully", HttpStatus.OK, estate.lease(id)));
    }

    @PostMapping("/real-estate/leases")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "Let a unit {locationId, tenantName, startsOn, endsOn, rentAmount, rentPeriod MONTHLY|QUARTERLY|YEARLY, tenantPhone?, "
            + "tenantEmail?, currency?, deposit?, notes?}: one active lease per unit")
    public ResponseEntity<ApiResponse<RealEstateService.LeaseView>> createLease(@RequestBody RealEstateService.LeaseIn request) {
        return new ResponseEntity<>(ApiResponse.success("Lease recorded", HttpStatus.CREATED, estate.createLease(request)), HttpStatus.CREATED);
    }

    @PatchMapping("/real-estate/leases/{id}")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "Change a lease {version, ...; clearDeposit}: a renewal is a new endsOn (reminded about afresh)")
    public ResponseEntity<ApiResponse<RealEstateService.LeaseView>> updateLease(@PathVariable UUID id, @RequestBody RealEstateService.LeaseIn request) {
        return ResponseEntity.ok(ApiResponse.success("Lease saved", HttpStatus.OK, estate.updateLease(id, request)));
    }

    @PostMapping("/real-estate/leases/{id}/end")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "The tenant has left {version, endedOn?, note?}: the unit is vacant and the tenant link stops")
    public ResponseEntity<ApiResponse<RealEstateService.LeaseView>> endLease(@PathVariable UUID id, @RequestBody RealEstateService.LeaseEnd request) {
        return ResponseEntity.ok(ApiResponse.success("Lease ended", HttpStatus.OK, estate.endLease(id, request)));
    }

    @PostMapping("/real-estate/leases/{id}/tenant-link")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "A new link to the tenant's fault page (the old one stops); shown once, give it to the tenant")
    public ResponseEntity<ApiResponse<RealEstateService.TenantLink>> tenantLink(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Tenant link created", HttpStatus.OK, estate.tenantLink(id)));
    }

    @DeleteMapping("/real-estate/leases/{id}/tenant-link")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "Stop the tenant link")
    public ResponseEntity<ApiResponse<RealEstateService.LeaseView>> revokeTenantLink(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Tenant link stopped", HttpStatus.OK, estate.revokeTenantLink(id)));
    }

    // ---- the document vault

    @GetMapping("/real-estate/documents")
    @PreAuthorize("@access.can('PROPERTY_VIEW')")
    @Operation(summary = "The document vault (?locationId= with the places below it, &docType=&expiringWithin=days&branchId=); "
            + "a file's link: GET /media/{mediaId}/download-url")
    public ResponseEntity<ApiResponse<List<RealEstateService.DocumentView>>> documents(@RequestParam(required = false) @Nullable UUID locationId,
                                                                                      @RequestParam(required = false) ReDocument.@Nullable DocType docType,
                                                                                      @RequestParam(required = false) @Nullable Integer expiringWithin,
                                                                                      @RequestParam(required = false) @Nullable UUID branchId) {
        return ResponseEntity.ok(ApiResponse.success("Documents retrieved successfully", HttpStatus.OK,
                estate.documents(locationId, docType, expiringWithin, branchId)));
    }

    @GetMapping("/real-estate/documents/{id}")
    @PreAuthorize("@access.can('PROPERTY_VIEW')")
    @Operation(summary = "A document of the vault")
    public ResponseEntity<ApiResponse<RealEstateService.DocumentView>> document(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Document retrieved successfully", HttpStatus.OK, estate.document(id)));
    }

    @PostMapping("/real-estate/documents")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "File a document {locationId, docType TITLE_DEED|SITE_PLAN|BUILDING_PERMIT|LEASE_AGREEMENT|INSURANCE|FIRE_CERTIFICATE|"
            + "VALUATION|SURVEY|TAX_RECEIPT|OTHER, title, mediaId (an uploaded DOCUMENT), reference?, issuedOn?, expiresOn?, notes?}")
    public ResponseEntity<ApiResponse<RealEstateService.DocumentView>> fileDocument(@RequestBody RealEstateService.DocumentIn request) {
        return new ResponseEntity<>(ApiResponse.success("Document filed", HttpStatus.CREATED, estate.fileDocument(request)), HttpStatus.CREATED);
    }

    @PatchMapping("/real-estate/documents/{id}")
    @PreAuthorize("@access.can('PROPERTY_MANAGE')")
    @Operation(summary = "Change a document's details {version, title, reference, issuedOn, expiresOn, docType, notes; clearIssuedOn, clearExpiresOn}")
    public ResponseEntity<ApiResponse<RealEstateService.DocumentView>> updateDocument(@PathVariable UUID id,
                                                                                     @RequestBody RealEstateService.DocumentIn request) {
        return ResponseEntity.ok(ApiResponse.success("Document saved", HttpStatus.OK, estate.updateDocument(id, request)));
    }

    // ---- the tenant's page (no sign-in; rate-limited before any transaction opens)

    @GetMapping("/public/tenant/{token}")
    @Operation(summary = "Tenant fault page: the unit and the assets there a fault can be reported on")
    public ResponseEntity<ApiResponse<RealEstateService.TenantPage>> tenantPage(@PathVariable String token, HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("tenant-page", http.getRemoteAddr()), viewsPerAddressPerMinute, Duration.ofMinutes(1),
                "Too many requests. Try again in a minute.");
        return ResponseEntity.ok(ApiResponse.success("Tenant page", HttpStatus.OK, estate.tenantPage(token)));
    }

    @PostMapping("/public/tenant/{token}/faults")
    @Operation(summary = "Tenant fault page: report a fault {assetId, description, usable, name?, phone?}; answers its reference")
    public ResponseEntity<ApiResponse<RealEstateService.TenantReported>> tenantFault(@PathVariable String token,
                                                                                   @RequestBody RealEstateService.TenantFault request,
                                                                                   HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        limiter.consume(RateLimiter.bucket("tenant-report-ip", ip), reportsPerAddressPerHour, Duration.ofHours(1), "Too many reports. Try again later.");
        if (FaultRules.looksLikeToken(token)) {
            limiter.consume(RateLimiter.bucket("tenant-report-unit", FaultRules.hash(token)), reportsPerUnitPerDay, Duration.ofDays(1),
                    "This unit has reported several faults today. They are being looked at.");
        }
        return new ResponseEntity<>(ApiResponse.success("Thank you: the fault is reported", HttpStatus.CREATED,
                estate.tenantFault(token, request, ip)), HttpStatus.CREATED);
    }
}
