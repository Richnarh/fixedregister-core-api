package com.fixedregister.asset.api;

import com.fixedregister.asset.application.ImportService;
import com.fixedregister.storage.Uploads;
import com.fixedregister.utils.ApiResponse;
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

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Importing assets from Excel, one sector at a time: template, upload, check (the report), commit. ASSET_IMPORT. */
@RestController
@NullMarked
@Tag(name = "Assets")
@RequestMapping("/imports")
public class ImportController {
    private final ImportService imports;

    public ImportController(ImportService imports) {
        this.imports = imports;
    }

    public record UploadRequest(long size) {
    }

    public record ValidateRequest(@Nullable String sectorCode, @Nullable String key, @Nullable String fileName) {
    }

    @GetMapping("/template")
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "The sector's import workbook (.xlsx): its columns, lists and help sheets")
    public ResponseEntity<byte[]> template(@RequestParam(required = false) @Nullable String sector) {
        byte[] xlsx = imports.template(sector);
        String name = "assets-" + (sector == null ? "" : sector.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "")) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(Uploads.XLSX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(xlsx);
    }

    @PostMapping("/upload-url")
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "Where to upload the filled-in workbook (at most 10 MB), then send its key to POST /imports")
    public ResponseEntity<ApiResponse<Uploads.Ticket>> uploadUrl(@RequestBody UploadRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Upload link created", HttpStatus.OK, imports.ticket(request.size())));
    }

    @PostMapping
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "Check an uploaded workbook in full: the import job with its report (VALIDATED or INVALID)")
    public ResponseEntity<ApiResponse<ImportService.JobView>> validate(@RequestBody ValidateRequest request) {
        return new ResponseEntity<>(ApiResponse.success("Import checked", HttpStatus.CREATED,
                imports.validate(request.sectorCode(), request.key(), request.fileName())), HttpStatus.CREATED);
    }

    @GetMapping
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "The latest 50 imports, newest first (without their reports)")
    public ResponseEntity<ApiResponse<List<ImportService.JobView>>> list() {
        return ResponseEntity.ok(ApiResponse.success("Imports retrieved successfully", HttpStatus.OK, imports.list()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "An import with its report (the first 1000 problems, by row)")
    public ResponseEntity<ApiResponse<ImportService.JobView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Import retrieved successfully", HttpStatus.OK, imports.get(id)));
    }

    @PostMapping("/{id}/commit")
    @PreAuthorize("@access.can('ASSET_IMPORT')")
    @Operation(summary = "Register every row of a VALIDATED import, all or nothing (the file is checked again first)")
    public ResponseEntity<ApiResponse<ImportService.JobView>> commit(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Import committed", HttpStatus.OK, imports.commit(id)));
    }
}
