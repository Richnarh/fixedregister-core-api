package com.pointregister.finance.api;

import com.pointregister.finance.application.OpeningBalanceService;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Opening balances: the template, the upload, the check with its report, and the import. */
@RestController
@RequestMapping("/finance/opening-balances")
@NullMarked
@Tag(name = "Finance")
public class OpeningBalanceController {
    private final OpeningBalanceService openings;

    public OpeningBalanceController(OpeningBalanceService openings) {
        this.openings = openings;
    }

    public record UploadRequest(long size) {
    }

    @GetMapping("/template")
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT')")
    @Operation(summary = "The opening balance workbook (.xlsx): an Assets sheet and a Pools sheet")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(Uploads.XLSX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("opening-balances.xlsx").build().toString())
                .body(openings.template());
    }

    @PostMapping("/upload-url")
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT')")
    @Operation(summary = "Where to upload the filled-in workbook (at most 10 MB), then send its key to POST /finance/opening-balances")
    public ResponseEntity<ApiResponse<Uploads.Ticket>> uploadUrl(@RequestBody UploadRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Upload link created", HttpStatus.OK, openings.ticket(request.size())));
    }

    @PostMapping
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT')")
    @Operation(summary = "Check an uploaded workbook {key, fileName, cutOver yyyy-mm, trialCost, trialAccumulated}: the job with its report")
    public ResponseEntity<ApiResponse<OpeningBalanceService.JobView>> validate(@RequestBody OpeningBalanceService.Upload request) {
        return new ResponseEntity<>(ApiResponse.success("Opening balances checked", HttpStatus.CREATED, openings.validate(request)),
                HttpStatus.CREATED);
    }

    @GetMapping
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT') or @access.can('FINANCE_VIEW')")
    @Operation(summary = "The latest opening balance imports")
    public ResponseEntity<ApiResponse<List<OpeningBalanceService.JobView>>> list() {
        return ResponseEntity.ok(ApiResponse.success("Imports retrieved successfully", HttpStatus.OK, openings.list()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT') or @access.can('FINANCE_VIEW')")
    @Operation(summary = "An import with its validation report and totals against the trial balance")
    public ResponseEntity<ApiResponse<OpeningBalanceService.JobView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Import retrieved successfully", HttpStatus.OK, openings.get(id)));
    }

    @PostMapping("/{id}/commit")
    @PreAuthorize("@access.can('OPENING_BALANCE_IMPORT')")
    @Operation(summary = "Import a checked file {version, mismatchNote (to accept totals that differ from the trial balance)}")
    public ResponseEntity<ApiResponse<OpeningBalanceService.JobView>> commit(@PathVariable UUID id,
                                                                           @RequestBody OpeningBalanceService.Commit request) {
        return ResponseEntity.ok(ApiResponse.success("Opening balances imported", HttpStatus.OK, openings.commit(id, request)));
    }
}
