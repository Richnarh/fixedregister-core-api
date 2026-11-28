package com.fixedregister.audit.api;

import com.fixedregister.audit.application.AuditLogService;
import com.fixedregister.factory.Pagination;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.ApiResponse;
import com.fixedregister.utils.AppTime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@NullMarked
@Tag(name = "Audit log")
@RequestMapping("/audit-log")
public class AuditLogController {
    private static final int MAX_PAGE_SIZE = 200;

    private final AuditLogService auditLog;

    public AuditLogController(AuditLogService auditLog) {
        this.auditLog = auditLog;
    }

    @GetMapping
    @PreAuthorize("@access.can('AUDIT_VIEW')")
    @Operation(summary = "Search the audit log, newest first (?from=&to=&actorId=&action=&entityType=&entityId=)")
    public ResponseEntity<ApiResponse<PagedResult<AuditLogService.Entry>>> search(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) @Nullable String from, @RequestParam(required = false) @Nullable String to,
            @RequestParam(required = false) @Nullable UUID actorId, @RequestParam(required = false) @Nullable String action,
            @RequestParam(required = false) @Nullable String entityType, @RequestParam(required = false) @Nullable UUID entityId) {
        var filter = new AuditLogService.Filter(from, to, actorId, action, entityType, entityId);
        return ResponseEntity.ok(ApiResponse.success("Audit log retrieved successfully", HttpStatus.OK,
                auditLog.search(filter, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @PreAuthorize("@access.can('AUDIT_VIEW')")
    @Operation(summary = "Export the filtered audit log as CSV (at most 50,000 rows)")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) @Nullable String from, @RequestParam(required = false) @Nullable String to,
            @RequestParam(required = false) @Nullable UUID actorId, @RequestParam(required = false) @Nullable String action,
            @RequestParam(required = false) @Nullable String entityType, @RequestParam(required = false) @Nullable UUID entityId) {
        String csv = auditLog.exportCsv(new AuditLogService.Filter(from, to, actorId, action, entityType, entityId));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-log-" + AppTime.today() + ".csv\"")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
