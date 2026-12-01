package com.pointregister.maintenance.api;

import com.pointregister.maintenance.application.MaintenanceInsights;
import com.pointregister.maintenance.application.MaintenanceReports;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Operating hours, the asset's Maintenance tab, the dashboards and the maintenance reports. */
@RestController
@NullMarked
@Tag(name = "Maintenance: dashboards and reports")
public class MaintenanceInsightsController {
    private final MaintenanceInsights insights;
    private final MaintenanceReports reports;

    public MaintenanceInsightsController(MaintenanceInsights insights, MaintenanceReports reports) {
        this.insights = insights;
        this.reports = reports;
    }

    @GetMapping("/maintenance/operating-hours")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The categories with their own operating hours (others take their parent's, else 24/7)")
    public ResponseEntity<ApiResponse<List<MaintenanceInsights.HoursView>>> hours() {
        return ResponseEntity.ok(ApiResponse.success("Operating hours retrieved successfully", HttpStatus.OK, insights.hours()));
    }

    public record HoursIn(@Nullable JsonNode weeklySchedule) {
    }

    @PutMapping("/maintenance/operating-hours/{categoryId}")
    @PreAuthorize("@access.can('MAINTENANCE_SETTINGS')")
    @Operation(summary = "A category's weekly schedule {\"MON\": [[\"07:00\", \"18:00\"]], ...}; {} is 24/7, null takes the parent's")
    public ResponseEntity<ApiResponse<MaintenanceInsights.HoursView>> setHours(@PathVariable UUID categoryId, @RequestBody HoursIn request) {
        return ResponseEntity.ok(ApiResponse.success("Operating hours saved", HttpStatus.OK, insights.setHours(categoryId, request.weeklySchedule())));
    }

    @GetMapping("/assets/{id}/maintenance")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The asset's plans and next due, open work, history, downtime, lifetime and 12-month cost, uptime, repair-or-replace")
    public ResponseEntity<ApiResponse<MaintenanceInsights.AssetMaintenance>> asset(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Maintenance retrieved successfully", HttpStatus.OK, insights.asset(id)));
    }

    @GetMapping("/maintenance/summary")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Dashboard figures (?level=organisation|branch&branchId=&sector=); organisation adds branches, vendors and the cost trend")
    public ResponseEntity<ApiResponse<MaintenanceInsights.Summary>> summary(@RequestParam(defaultValue = "organisation") String level,
                                                                          @RequestParam(required = false) @Nullable UUID branchId,
                                                                          @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Summary retrieved successfully", HttpStatus.OK, insights.summary(level, branchId, sector)));
    }

    @GetMapping("/reports/maintenance/{type}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Maintenance reports (overdue, work-orders, costs, repair-replace, downtime, vendors, stock, part-movements, "
            + "below-minimum, calibration) as PDF or Excel (?format=pdf|xlsx&from=&to=&branchId=&sector=&disposition=inline)")
    public ResponseEntity<byte[]> report(@PathVariable String type, @RequestParam(defaultValue = "pdf") String format,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                         @RequestParam(required = false) @Nullable UUID branchId,
                                         @RequestParam(required = false) @Nullable String sector,
                                         @RequestParam(required = false) @Nullable String disposition) {
        MaintenanceReports.File file = reports.report(type, format, from, to, branchId, sector);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(("inline".equalsIgnoreCase(disposition) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.fileName()).build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(file.bytes(), headers, HttpStatus.OK);
    }
}
