package com.pointregister.finance.api;

import com.pointregister.factory.Pagination;
import com.pointregister.finance.application.DisposalService;
import com.pointregister.finance.domain.Disposal;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Disposals: requests and lots, approval levels and extra steps, carrying out (Phase 7). */
@RestController
@NullMarked
@Tag(name = "Disposals")
public class DisposalController {
    private static final int MAX_PAGE_SIZE = 200;
    private static final String VIEW = "@access.can('FINANCE_VIEW') or @access.can('DISPOSAL_REQUEST')";

    private final DisposalService disposals;

    public DisposalController(DisposalService disposals) {
        this.disposals = disposals;
    }

    @GetMapping("/disposals")
    @PreAuthorize(VIEW)
    @Operation(summary = "Disposals whose assets are all in reach, newest first (?status=&method=&branchId=&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<DisposalService.DisposalView>>> list(
            @RequestParam(required = false) Disposal.@Nullable Status status, @RequestParam(required = false) Disposal.@Nullable Method method,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Disposals retrieved successfully", HttpStatus.OK,
                disposals.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, method, branchId, sector)));
    }

    @GetMapping("/disposals/{id}")
    @PreAuthorize(VIEW)
    @Operation(summary = "One disposal: its assets with net book value, proceeds share and gain or loss, extra steps, approval")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Disposal retrieved successfully", HttpStatus.OK, disposals.get(id)));
    }

    @PostMapping("/disposals")
    @PreAuthorize("@access.can('DISPOSAL_REQUEST')")
    @Operation(summary = "A draft request {assetIds, method, reason, estimatedProceeds?, currency?, sourceType? (ASSET, WORK_ORDER), sourceId?, extraSteps?, mediaIds?}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> create(@RequestBody DisposalService.NewDisposal request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Disposal created successfully", HttpStatus.CREATED, disposals.create(request)));
    }

    @PatchMapping("/disposals/{id}")
    @PreAuthorize("@access.can('DISPOSAL_REQUEST')")
    @Operation(summary = "Change a draft {version, assetIds?, method?, reason?, estimatedProceeds?, currency?, extraSteps?, mediaIds?}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> update(@PathVariable UUID id, @RequestBody DisposalService.DisposalChange request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal updated successfully", HttpStatus.OK, disposals.update(id, request)));
    }

    @PostMapping("/disposals/{id}/submit")
    @PreAuthorize("@access.can('DISPOSAL_REQUEST')")
    @Operation(summary = "Into the approval levels and extra steps {version}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> submit(@PathVariable UUID id, @RequestBody DisposalService.Submit request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal submitted successfully", HttpStatus.OK, disposals.submit(id, request)));
    }

    @PostMapping("/disposals/{id}/approve")
    @PreAuthorize("@access.can('DISPOSAL_APPROVE')")
    @Operation(summary = "Approve the current level {note?}, or confirm an extra step {extraStep, reference, note?}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> approve(@PathVariable UUID id,
            @RequestBody(required = false) DisposalService.@Nullable Approve request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal approved successfully", HttpStatus.OK, disposals.approve(id, request)));
    }

    @PostMapping("/disposals/{id}/reject")
    @PreAuthorize("@access.can('DISPOSAL_APPROVE')")
    @Operation(summary = "Reject {note}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> reject(@PathVariable UUID id, @RequestBody DisposalService.Reject request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal rejected", HttpStatus.OK, disposals.reject(id, request)));
    }

    @PostMapping("/disposals/{id}/execute")
    @PreAuthorize("@access.can('DISPOSAL_EXECUTE')")
    @Operation(summary = "Carry out {version, disposalDate, actualProceeds, costs?, buyer?, allocation? (BY_NBV, MANUAL), shares?, movementId?, mediaIds}")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> execute(@PathVariable UUID id, @RequestBody DisposalService.Execution request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal carried out successfully", HttpStatus.OK, disposals.execute(id, request)));
    }

    @GetMapping(value = "/disposals/{id}/certificate", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(VIEW)
    @Operation(summary = "The disposal certificate (PDF) of an executed disposal (?disposition=inline)")
    public ResponseEntity<byte[]> certificate(@PathVariable UUID id, @RequestParam(required = false) @Nullable String disposition) {
        DisposalService.Pdf pdf = disposals.certificate(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(("inline".equalsIgnoreCase(disposition) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(pdf.fileName()).build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(pdf.bytes(), headers, HttpStatus.OK);
    }

    @PostMapping("/disposals/{id}/cancel")
    @PreAuthorize("@access.can('DISPOSAL_REQUEST') or @access.can('DISPOSAL_APPROVE')")
    @Operation(summary = "Withdraw an open disposal {note?} (the requester or an approver)")
    public ResponseEntity<ApiResponse<DisposalService.DisposalView>> cancel(@PathVariable UUID id,
            @RequestBody(required = false) DisposalService.@Nullable Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Disposal cancelled", HttpStatus.OK, disposals.cancel(id, request)));
    }
}
