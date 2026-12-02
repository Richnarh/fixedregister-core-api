package com.pointregister.healthcare.api;

import com.pointregister.factory.Pagination;
import com.pointregister.healthcare.application.HealthcareRules;
import com.pointregister.healthcare.application.HealthcareService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The Healthcare pack: uptime by department (UPTIME_BY_DEPARTMENT), the calibration schedule (CALIBRATION) and vendor
 * service levels (VENDOR_SERVICE_LEVELS), over the HEALTHCARE sector's devices in reach. Each answers 404
 * FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Healthcare")
public class HealthcareController {
    private final HealthcareService healthcare;

    public HealthcareController(HealthcareService healthcare) {
        this.healthcare = healthcare;
    }

    @GetMapping("/healthcare/uptime")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Uptime by department over a period (?from=&to=, a month back by default; &branchId=&sector=&department=): each department's "
            + "devices, down now, scheduled and down hours, uptime %; with department, its every device, else the 20 lowest")
    public ResponseEntity<ApiResponse<HealthcareService.Uptime>> uptime(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @Nullable String department) {
        return ResponseEntity.ok(ApiResponse.success("Uptime retrieved successfully", HttpStatus.OK,
                healthcare.uptime(from, to, branchId, sector, department)));
    }

    @GetMapping("/healthcare/calibration")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The calibration schedule (?state=OVERDUE|DUE_SOON|OK|NOT_PLANNED&dueWithin=days&branchId=&sector=&department=): each "
            + "device's last calibration, next due (from its calibration plan, else its Calibration due field), the last work order and "
            + "certificate (GET /media/{id}/download-url), an open one; counts by state (after dueWithin and department)")
    public ResponseEntity<ApiResponse<HealthcareService.Calibration>> calibration(
            @RequestParam(required = false) HealthcareRules.@Nullable CalibrationState state,
            @RequestParam(required = false) @Nullable Integer dueWithin,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @Nullable String department) {
        return ResponseEntity.ok(ApiResponse.success("Calibration schedule retrieved successfully", HttpStatus.OK,
                healthcare.calibration(state, dueWithin, branchId, sector, department)));
    }

    @GetMapping("/healthcare/departments")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The departments of the devices in scope (?branchId=&sector=), with how many devices each, for the filters")
    public ResponseEntity<ApiResponse<java.util.List<HealthcareService.DepartmentCount>>> departments(
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Departments retrieved successfully", HttpStatus.OK, healthcare.departments(branchId, sector)));
    }

    @GetMapping("/healthcare/vendors")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Vendor service levels over a period (?from=&to=&branchId=&sector=): work orders, open, response and resolution "
            + "targets met and missed with rates, average hours to start and complete, downtime, contracts in force")
    public ResponseEntity<ApiResponse<HealthcareService.VendorLevels>> vendors(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Vendor service levels retrieved successfully", HttpStatus.OK,
                healthcare.vendors(from, to, branchId, sector)));
    }

    @GetMapping("/healthcare/vendors/work-orders")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A vendor's work orders on the devices (?vendorId=&from=&to=&branchId=&sector=), newest first, with their SLA results")
    public ResponseEntity<ApiResponse<PagedResult<HealthcareService.VendorWorkOrder>>> vendorWorkOrders(
            @RequestParam(required = false) @Nullable UUID vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Work orders retrieved successfully", HttpStatus.OK,
                healthcare.vendorWorkOrders(vendorId, from, to, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }
}
