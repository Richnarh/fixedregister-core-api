package com.pointregister.mining.api;

import com.pointregister.factory.Pagination;
import com.pointregister.mining.application.MiningRules;
import com.pointregister.mining.application.MiningService;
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

/**
 * The Mining and Heavy Equipment pack: component life by hours (COMPONENT_LIFE), the availability report
 * (AVAILABILITY_REPORT) and site transfers (SITE_TRANSFERS); criticality is the shared {@code /criticality}. Each
 * answers 404 FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Mining")
public class MiningController {
    private final MiningService mining;

    public MiningController(MiningService mining) {
        this.mining = mining;
    }

    @GetMapping("/mining/components")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The major components (?branchId=&sector=&state=OK|DUE_SOON|OVERDUE|NO_LIFE&machineId=): hours (run with the machine's "
            + "meter while fitted), expected life, % used, hours left, the machine it is on, the projected change-out day; most used first")
    public ResponseEntity<ApiResponse<List<MiningService.ComponentLine>>> components(@RequestParam(required = false) @Nullable UUID branchId,
                                                                                    @RequestParam(required = false) @Nullable String sector,
                                                                                    @RequestParam(required = false) MiningRules.@Nullable LifeState state,
                                                                                    @RequestParam(required = false) @Nullable UUID machineId) {
        return ResponseEntity.ok(ApiResponse.success("Components retrieved successfully", HttpStatus.OK,
                mining.components(branchId, sector, state, machineId)));
    }

    @GetMapping("/mining/components/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A component and every fit it has had, latest first")
    public ResponseEntity<ApiResponse<MiningService.ComponentDetail>> component(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Component retrieved successfully", HttpStatus.OK, mining.component(id)));
    }

    @PostMapping("/mining/components/{id}/fit")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "Fit the component to a machine {machineId, componentHours? (default: its hours now), machineHours? (default: the "
            + "machine's last reading), fittedAt?, note?}")
    public ResponseEntity<ApiResponse<MiningService.ComponentDetail>> fit(@PathVariable UUID id, @RequestBody MiningService.FitIn request) {
        return ResponseEntity.ok(ApiResponse.success("Component fitted", HttpStatus.OK, mining.fit(id, request)));
    }

    @PostMapping("/mining/components/{id}/remove")
    @PreAuthorize("@access.can('WORK_ORDER_EXECUTE')")
    @Operation(summary = "Take the component off its machine {version (the fit's), reason REBUILD|FAILED|EXCHANGE|SOLD|OTHER, machineHours?, "
            + "rebuilt? (starts again from zero; REBUILD implies it), removedAt?, note?}")
    public ResponseEntity<ApiResponse<MiningService.ComponentDetail>> remove(@PathVariable UUID id, @RequestBody MiningService.RemoveIn request) {
        return ResponseEntity.ok(ApiResponse.success("Component taken off", HttpStatus.OK, mining.remove(id, request)));
    }

    @GetMapping("/mining/machines/{id}/components")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The components on a machine now")
    public ResponseEntity<ApiResponse<List<MiningService.ComponentLine>>> machineComponents(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Components retrieved successfully", HttpStatus.OK, mining.machineComponents(id)));
    }

    @GetMapping("/mining/availability")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The availability report (?from=&to=, a month back by default; &groupBy=CATEGORY|BRANCH|MACHINE&branchId=&sector=): "
            + "scheduled, down, available and run hours, physical availability, use of availability, breakdowns, MTBF, MTTR; and the fleet's total")
    public ResponseEntity<ApiResponse<MiningService.Availability>> availability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @Nullable String groupBy) {
        return ResponseEntity.ok(ApiResponse.success("Availability retrieved successfully", HttpStatus.OK,
                mining.availability(from, to, branchId, sector, groupBy)));
    }

    @GetMapping("/mining/sites")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Each site in reach with its machines (?sector=): how many, available, down, on the way out and in, by category")
    public ResponseEntity<ApiResponse<List<MiningService.SiteLine>>> sites(@RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Sites retrieved successfully", HttpStatus.OK, mining.sites(sector)));
    }

    @GetMapping("/mining/site-transfers")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The moves between sites carrying the pack's machines (?status=IN_TRANSIT|RECEIVED|...&branchId=&sector=&page=&size=), "
            + "newest first, with each machine's engine hours at dispatch and arrival (ranInTransit: driven, not carried); "
            + "the moves themselves are made with /movements")
    public ResponseEntity<ApiResponse<PagedResult<MiningService.SiteTransfer>>> siteTransfers(
            @RequestParam(required = false) @Nullable String status, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Site transfers retrieved successfully", HttpStatus.OK,
                mining.siteTransfers(status, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }
}
