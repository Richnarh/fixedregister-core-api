package com.pointregister.report.api;

import com.pointregister.report.application.ExportService;
import com.pointregister.report.application.PassportService;
import com.pointregister.report.application.ReportService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Reports (PDF or Excel), the asset passport, and full data exports. Reports need REPORT_VIEW and show only what the
 * person reaches; the passport needs ASSET_VIEW; exports need REPORT_VIEW and a reach over the whole organisation.
 */
@RestController
@NullMarked
@Tag(name = "Reports and exports")
public class ReportController {
    private final ReportService reports;
    private final PassportService passports;
    private final ExportService exports;

    public ReportController(ReportService reports, PassportService passports, ExportService exports) {
        this.reports = reports;
        this.passports = passports;
        this.exports = exports;
    }

    @GetMapping("/reports/{type}")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "A report as PDF (format=pdf, default) or Excel (format=xlsx): register, by-branch, by-location "
            + "(branchId or locationId), by-custodian, missing, stocktake (id), movements (from, to, status), inventory (level, id), "
            + "audit-pack (from, to: a ZIP). Narrowed by branchId and sector; asAt a past day where it applies. "
            + "disposition=inline shows a PDF in a preview pane instead of downloading it")
    public ResponseEntity<byte[]> report(@PathVariable String type,
                                         @RequestParam(required = false) @Nullable String format,
                                         @RequestParam(required = false) @Nullable String disposition,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate asAt,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                         @RequestParam(required = false) @Nullable UUID branchId,
                                         @RequestParam(required = false) @Nullable UUID locationId,
                                         @RequestParam(required = false) @Nullable UUID id,
                                         @RequestParam(required = false) @Nullable String sector,
                                         @RequestParam(required = false) @Nullable String level,
                                         @RequestParam(required = false) @Nullable List<String> status) {
        ReportService.Params p = new ReportService.Params(asAt, from, to, branchId, locationId, id, sector, level, status);
        return file(reports.report(ReportService.Type.of(type), p, format), disposition);
    }

    @GetMapping("/assets/{id}/passport")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The asset's passport (PDF): details, photo, QR code, its whole history, custody, movements and damage")
    public ResponseEntity<byte[]> passport(@PathVariable UUID id, @RequestParam(required = false) @Nullable String disposition) {
        return file(passports.passport(id), disposition);
    }

    @PostMapping("/exports")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "Ask for a full data export (every table as CSV, and the files unless includeMedia is false); "
            + "it is made in the background: follow GET /exports/{id}")
    public ResponseEntity<ApiResponse<ExportService.ExportView>> createExport(@RequestBody(required = false) @Nullable ExportRequest request) {
        return new ResponseEntity<>(ApiResponse.success("Export started", HttpStatus.ACCEPTED,
                exports.create(request == null ? null : request.includeMedia())), HttpStatus.ACCEPTED);
    }

    public record ExportRequest(@Nullable Boolean includeMedia) {
    }

    @GetMapping("/exports")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "The organisation's data exports, newest first")
    public ResponseEntity<ApiResponse<List<ExportService.ExportView>>> exports() {
        return ResponseEntity.ok(ApiResponse.success("Exports retrieved successfully", HttpStatus.OK, exports.list()));
    }

    @GetMapping("/exports/{id}")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "One data export: QUEUED, RUNNING, DONE or FAILED")
    public ResponseEntity<ApiResponse<ExportService.ExportView>> export(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Export retrieved successfully", HttpStatus.OK, exports.get(id)));
    }

    @GetMapping("/exports/{id}/download-url")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "A short-lived link to download a finished export's ZIP")
    public ResponseEntity<ApiResponse<ExportService.Download>> download(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Download link created", HttpStatus.OK, exports.downloadUrl(id)));
    }

    /**
     * The file, to download ({@code attachment}, the default) or to show in a preview pane ({@code disposition=inline},
     * for a PDF; a workbook or ZIP is always a download).
     */
    private static ResponseEntity<byte[]> file(ReportService.File f, String disposition) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(f.contentType()));
        boolean inline = "inline".equalsIgnoreCase(disposition) && MediaType.APPLICATION_PDF_VALUE.equals(f.contentType());
        headers.setContentDisposition((inline ? ContentDisposition.inline() : ContentDisposition.attachment()).filename(f.fileName()).build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(f.bytes(), headers, HttpStatus.OK);
    }
}
