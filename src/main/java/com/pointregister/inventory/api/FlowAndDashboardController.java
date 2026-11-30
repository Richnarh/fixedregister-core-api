package com.pointregister.inventory.api;

import com.pointregister.inventory.application.AssetFlowRules;
import com.pointregister.inventory.application.AssetFlowService;
import com.pointregister.inventory.application.DashboardService;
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
import java.util.UUID;

/** The asset flow report (opening to closing) and the dashboard. */
@RestController
@NullMarked
@Tag(name = "Inventory")
public class FlowAndDashboardController {
    private final AssetFlowService flow;
    private final DashboardService dashboard;

    public FlowAndDashboardController(AssetFlowService flow, DashboardService dashboard) {
        this.flow = flow;
        this.dashboard = dashboard;
    }

    @GetMapping("/reports/asset-flow")
    @PreAuthorize("@access.can('REPORT_VIEW') or @access.can('INVENTORY_VIEW')")
    @Operation(summary = "Opening, additions, transfers in and out, reclassifications, exits by type, value changes and closing, "
            + "by count and cost per currency (?from=&to=&level=organisation|branch|sector|category&id=&sector=)")
    public ResponseEntity<ApiResponse<AssetFlowService.Report>> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable String level, @RequestParam(required = false) @Nullable UUID id,
            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Asset flow retrieved successfully", HttpStatus.OK,
                flow.report(from, to, level, id, sector)));
    }

    @GetMapping("/reports/asset-flow/assets")
    @PreAuthorize("@access.can('REPORT_VIEW') or @access.can('INVENTORY_VIEW')")
    @Operation(summary = "The assets behind one line of the asset flow (?line=ADDITION|...|OPENING|CLOSING, same filters, page, size)")
    public ResponseEntity<ApiResponse<PagedResult<AssetFlowService.FlowAsset>>> assets(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable String level, @RequestParam(required = false) @Nullable UUID id,
            @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) AssetFlowRules.@Nullable Line line,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(ApiResponse.success("Assets retrieved successfully", HttpStatus.OK,
                flow.assets(from, to, level, id, sector, line, page, size)));
    }

    @GetMapping("/dashboard")
    @PreAuthorize("@access.can('INVENTORY_VIEW')")
    @Operation(summary = "Totals, the branch tree with counts, what needs attention (missing, damaged, due for verification) and "
            + "movements (?branchId=&sector=&verifyDays=365)")
    public ResponseEntity<ApiResponse<DashboardService.Dashboard>> dashboard(
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable Integer verifyDays,
            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Dashboard retrieved successfully", HttpStatus.OK,
                dashboard.dashboard(branchId, verifyDays, sector)));
    }
}
