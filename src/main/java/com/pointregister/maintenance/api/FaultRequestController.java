package com.pointregister.maintenance.api;

import com.pointregister.factory.Pagination;
import com.pointregister.identity.application.RateLimiter;
import com.pointregister.maintenance.application.FaultRequestService;
import com.pointregister.maintenance.application.FaultRules;
import com.pointregister.maintenance.application.PublicFaultService;
import com.pointregister.maintenance.domain.FaultRequest;
import com.pointregister.records.PagedResult;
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
import java.util.UUID;

/** Fault requests: the inbox and its triage, each asset's public QR link, and the public fault page (no sign-in). */
@RestController
@NullMarked
@Tag(name = "Maintenance: faults")
public class FaultRequestController {
    private static final int MAX_PAGE_SIZE = 100;

    private final FaultRequestService faults;
    private final PublicFaultService publicFaults;
    private final RateLimiter limiter;
    private final int reportsPerAssetPerDay;
    private final int reportsPerAddressPerHour;
    private final int viewsPerAddressPerMinute;

    public FaultRequestController(FaultRequestService faults, PublicFaultService publicFaults, RateLimiter limiter,
                                  @Value("${maintenance.public-faults.per-asset-per-day:5}") int reportsPerAssetPerDay,
                                  @Value("${maintenance.public-faults.per-address-per-hour:10}") int reportsPerAddressPerHour,
                                  @Value("${maintenance.public-faults.views-per-address-per-minute:60}") int viewsPerAddressPerMinute) {
        this.faults = faults;
        this.publicFaults = publicFaults;
        this.limiter = limiter;
        this.reportsPerAssetPerDay = reportsPerAssetPerDay;
        this.reportsPerAddressPerHour = reportsPerAddressPerHour;
        this.viewsPerAddressPerMinute = viewsPerAddressPerMinute;
    }

    // ---- the inbox

    @GetMapping("/fault-requests")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Fault requests in reach, newest first (?status=NEW|CONVERTED|MERGED|DISMISSED&branchId=&sector=&assetId=&channel=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<FaultRequestService.FaultView>>> list(
            @RequestParam(required = false) FaultRequest.@Nullable Status status, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector, @RequestParam(required = false) @Nullable UUID assetId,
            @RequestParam(required = false) FaultRequest.@Nullable Channel channel,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Fault requests retrieved successfully", HttpStatus.OK,
                faults.list(new FaultRequestService.Filter(status, branchId, sector, assetId, channel),
                        Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/fault-requests")
    @PreAuthorize("@access.can('FAULT_REPORT')")
    @Operation(summary = "Report a fault on an asset: description, still usable (not usable starts downtime), priority, the reporter's uploaded files")
    public ResponseEntity<ApiResponse<FaultRequestService.FaultView>> create(@RequestBody FaultRequestService.NewFault request) {
        return new ResponseEntity<>(ApiResponse.success("Fault reported", HttpStatus.CREATED, faults.create(request)), HttpStatus.CREATED);
    }

    @GetMapping("/fault-requests/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A fault request")
    public ResponseEntity<ApiResponse<FaultRequestService.FaultView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Fault request retrieved successfully", HttpStatus.OK, faults.get(id)));
    }

    @PostMapping("/fault-requests/{id}/convert")
    @PreAuthorize("@access.can('WORK_ORDER_CREATE')")
    @Operation(summary = "Make a work order of the request (corrective unless said; out of service when it was reported unusable)")
    public ResponseEntity<ApiResponse<FaultRequestService.FaultView>> convert(@PathVariable UUID id, @RequestBody FaultRequestService.Convert request) {
        return ResponseEntity.ok(ApiResponse.success("Work order created", HttpStatus.OK, faults.convert(id, request)));
    }

    @PostMapping("/fault-requests/{id}/merge")
    @PreAuthorize("@access.can('WORK_ORDER_CREATE')")
    @Operation(summary = "Add the request to an open work order on the same asset")
    public ResponseEntity<ApiResponse<FaultRequestService.FaultView>> merge(@PathVariable UUID id, @RequestBody FaultRequestService.Merge request) {
        return ResponseEntity.ok(ApiResponse.success("Fault request merged", HttpStatus.OK, faults.merge(id, request)));
    }

    @PostMapping("/fault-requests/{id}/dismiss")
    @PreAuthorize("@access.can('WORK_ORDER_CREATE')")
    @Operation(summary = "Dismiss the request, with a reason; the downtime it started ends")
    public ResponseEntity<ApiResponse<FaultRequestService.FaultView>> dismiss(@PathVariable UUID id, @RequestBody FaultRequestService.Dismiss request) {
        return ResponseEntity.ok(ApiResponse.success("Fault request dismissed", HttpStatus.OK, faults.dismiss(id, request)));
    }

    // ---- an asset's public link

    @GetMapping("/assets/{id}/public-token")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Whether the asset has a live QR fault link (the token is shown only when made), and whether public reporting is on")
    public ResponseEntity<ApiResponse<PublicFaultService.LinkView>> link(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Fault link retrieved successfully", HttpStatus.OK, publicFaults.link(id)));
    }

    @PostMapping("/assets/{id}/public-token")
    @PreAuthorize("@access.can('MAINTENANCE_SETTINGS')")
    @Operation(summary = "Make a new QR fault link for the asset (the old one stops working); the token and URL are in this answer only")
    public ResponseEntity<ApiResponse<PublicFaultService.LinkView>> rotate(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Fault link made", HttpStatus.OK, publicFaults.rotate(id)));
    }

    @DeleteMapping("/assets/{id}/public-token")
    @PreAuthorize("@access.can('MAINTENANCE_SETTINGS')")
    @Operation(summary = "Revoke the asset's QR fault link")
    public ResponseEntity<ApiResponse<PublicFaultService.LinkView>> revoke(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Fault link revoked", HttpStatus.OK, publicFaults.revoke(id)));
    }

    // ---- the public page (no sign-in; rate-limited before any transaction opens)

    @GetMapping("/public/faults/{token}")
    @Operation(summary = "Public fault page: the asset's name and branch only")
    public ResponseEntity<ApiResponse<PublicFaultService.PageView>> page(@PathVariable String token, HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("fault-page", http.getRemoteAddr()), viewsPerAddressPerMinute, Duration.ofMinutes(1),
                "Too many requests. Try again in a minute.");
        return ResponseEntity.ok(ApiResponse.success("Fault page", HttpStatus.OK, publicFaults.page(token)));
    }

    public record PhotoRequest(@Nullable String contentType, long size) {
    }

    @PostMapping("/public/faults/{token}/photos")
    @Operation(summary = "Public fault page: an upload ticket for one photo (up to 3 per report)")
    public ResponseEntity<ApiResponse<PublicFaultService.PhotoTicket>> photo(@PathVariable String token, @RequestBody PhotoRequest request,
                                                                          HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("fault-photo", http.getRemoteAddr()), reportsPerAddressPerHour * FaultRules.MAX_PUBLIC_PHOTOS,
                Duration.ofHours(1), "Too many uploads. Try again later.");
        // per asset too: a QR code anyone can scan never becomes a way to fill the organisation's storage
        if (FaultRules.looksLikeToken(token)) {
            limiter.consume(RateLimiter.bucket("fault-photo-asset", FaultRules.hash(token)), reportsPerAssetPerDay * FaultRules.MAX_PUBLIC_PHOTOS,
                    Duration.ofDays(1), "This asset has had many photos today. It is being looked at.");
        }
        return ResponseEntity.ok(ApiResponse.success("Upload ticket", HttpStatus.OK,
                publicFaults.photoTicket(token, request.contentType(), request.size())));
    }

    @PostMapping("/public/faults/{token}")
    @Operation(summary = "Public fault page: report the fault (description, still usable, optional name and phone, photo keys); "
            + "answers its reference")
    public ResponseEntity<ApiResponse<PublicFaultService.Reported>> report(@PathVariable String token,
                                                                         @RequestBody PublicFaultService.PublicReport request,
                                                                         HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        limiter.consume(RateLimiter.bucket("fault-report-ip", ip), reportsPerAddressPerHour, Duration.ofHours(1),
                "Too many reports. Try again later.");
        // per asset: the token stands for it (one live token per asset), so no lookup is needed to count
        if (FaultRules.looksLikeToken(token)) {
            limiter.consume(RateLimiter.bucket("fault-report-asset", FaultRules.hash(token)), reportsPerAssetPerDay, Duration.ofDays(1),
                    "This asset has been reported several times today. It is being looked at.");
        }
        return new ResponseEntity<>(ApiResponse.success("Thank you: the fault is reported", HttpStatus.CREATED,
                publicFaults.report(token, request, ip)), HttpStatus.CREATED);
    }
}
