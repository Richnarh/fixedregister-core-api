package com.pointregister.maintenance.api;

import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.application.MaintenancePlanService;
import com.pointregister.maintenance.application.MaintenanceSettingsService;
import com.pointregister.maintenance.application.MeterReadingService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Maintenance plans, meter readings and the maintenance settings. */
@RestController
@NullMarked
@Tag(name = "Maintenance")
public class MaintenancePlanController {
    private static final int MAX_PAGE_SIZE = 100;

    private final MaintenancePlanService plans;
    private final MeterReadingService meters;
    private final MaintenanceSettingsService settings;

    public MaintenancePlanController(MaintenancePlanService plans, MeterReadingService meters, MaintenanceSettingsService settings) {
        this.plans = plans;
        this.meters = meters;
        this.settings = settings;
    }

    // ---- plans

    @GetMapping("/maintenance-plans")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Plans in reach, by name (?branchId=&sector=&assetId=&active=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<MaintenancePlanService.PlanView>>> list(
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @Nullable UUID assetId, @RequestParam(required = false) @Nullable Boolean active,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Plans retrieved successfully", HttpStatus.OK,
                plans.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), branchId, sector, assetId, active)));
    }

    @PostMapping("/maintenance-plans")
    @PreAuthorize("@access.can('MAINTENANCE_PLAN_MANAGE')")
    @Operation(summary = "A plan for one asset, or every asset of a category in a branch: calendar, meter or whichever first")
    public ResponseEntity<ApiResponse<MaintenancePlanService.PlanView>> create(@RequestBody MaintenancePlanService.PlanIn request) {
        return new ResponseEntity<>(ApiResponse.success("Plan created", HttpStatus.CREATED, plans.create(request)), HttpStatus.CREATED);
    }

    @GetMapping("/maintenance-plans/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The plan and its checklist")
    public ResponseEntity<ApiResponse<MaintenancePlanService.PlanView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Plan retrieved successfully", HttpStatus.OK, plans.get(id)));
    }

    @PatchMapping("/maintenance-plans/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_PLAN_MANAGE')")
    @Operation(summary = "Change the triggers, lead time, checklist, defaults or blackout dates (send the version read)")
    public ResponseEntity<ApiResponse<MaintenancePlanService.PlanView>> update(@PathVariable UUID id,
                                                                             @RequestBody MaintenancePlanService.PlanChange request) {
        return ResponseEntity.ok(ApiResponse.success("Plan updated", HttpStatus.OK, plans.update(id, request)));
    }

    @PostMapping("/maintenance-plans/{id}/pause")
    @PreAuthorize("@access.can('MAINTENANCE_PLAN_MANAGE')")
    @Operation(summary = "Pause: no work is created")
    public ResponseEntity<ApiResponse<MaintenancePlanService.PlanView>> pause(@PathVariable UUID id, @RequestBody VersionBody request) {
        return ResponseEntity.ok(ApiResponse.success("Plan paused", HttpStatus.OK, plans.setActive(id, request.version(), false)));
    }

    @PostMapping("/maintenance-plans/{id}/resume")
    @PreAuthorize("@access.can('MAINTENANCE_PLAN_MANAGE')")
    @Operation(summary = "Resume a paused plan")
    public ResponseEntity<ApiResponse<MaintenancePlanService.PlanView>> resume(@PathVariable UUID id, @RequestBody VersionBody request) {
        return ResponseEntity.ok(ApiResponse.success("Plan resumed", HttpStatus.OK, plans.setActive(id, request.version(), true)));
    }

    @GetMapping("/maintenance-plans/{id}/schedule")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Upcoming due dates per asset (?from=&to=, up to a year; 90 days by default)")
    public ResponseEntity<ApiResponse<List<MaintenancePlanService.Due>>> schedule(@PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success("Schedule retrieved successfully", HttpStatus.OK, plans.schedule(id, from, to)));
    }

    // ---- meters

    @GetMapping("/assets/{id}/meter-readings")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The asset's meter readings, newest first (?fieldKey=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<MeterReadingService.ReadingView>>> readings(@PathVariable UUID id,
            @RequestParam(required = false) @Nullable String fieldKey,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Readings retrieved successfully", HttpStatus.OK,
                meters.list(id, fieldKey, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/assets/{id}/meter-readings")
    @PreAuthorize("@access.can('METER_READING_ENTER')")
    @Operation(summary = "A reading (a number field: km, hours, cycles); the asset's plans are checked at once")
    public ResponseEntity<ApiResponse<MeterReadingService.Entered>> addReading(@PathVariable UUID id,
                                                                             @RequestBody MeterReadingService.ReadingIn request) {
        return new ResponseEntity<>(ApiResponse.success("Reading saved", HttpStatus.CREATED, meters.add(id, request)), HttpStatus.CREATED);
    }

    // ---- settings

    @GetMapping("/maintenance/settings")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Service-level targets per priority, extra-cost tolerance, repair-or-replace %, public fault reporting, lead time")
    public ResponseEntity<ApiResponse<MaintenanceSettingsService.SettingsView>> settings() {
        return ResponseEntity.ok(ApiResponse.success("Settings retrieved successfully", HttpStatus.OK, settings.settings()));
    }

    @PutMapping("/maintenance/settings")
    @PreAuthorize("@access.can('MAINTENANCE_SETTINGS')")
    @Operation(summary = "Change the maintenance settings (send the version read; -1 before the first save)")
    public ResponseEntity<ApiResponse<MaintenanceSettingsService.SettingsView>> updateSettings(
            @RequestBody MaintenanceSettingsService.SettingsChange request) {
        return ResponseEntity.ok(ApiResponse.success("Settings saved", HttpStatus.OK, settings.update(request)));
    }

    /** A body with just the version read. */
    public record VersionBody(@Nullable Long version) {
    }
}
