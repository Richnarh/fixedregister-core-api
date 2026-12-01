package com.pointregister.finance.api;

import com.pointregister.finance.application.FinanceInsights;
import com.pointregister.finance.application.FinanceReports;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/** The finance dashboard, an asset's depreciation schedule to the end of its life, and the finance reports (Phase 7). */
@RestController
@NullMarked
@Tag(name = "Finance")
public class FinanceInsightsController {
    private final FinanceInsights insights;
    private final FinanceReports reports;

    public FinanceInsightsController(FinanceInsights insights, FinanceReports reports) {
        this.insights = insights;
        this.reports = reports;
    }

    @GetMapping("/finance/dashboard")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Cost, accumulated depreciation and net book value per book; this month's run; disposals waiting; "
            + "non-capitalised and incomplete counts (?branchId=&sector=)")
    public ResponseEntity<ApiResponse<FinanceInsights.Dashboard>> dashboard(@RequestParam(required = false) @Nullable UUID branchId,
                                                                            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Dashboard retrieved successfully", HttpStatus.OK, insights.dashboard(branchId, sector)));
    }

    @GetMapping("/assets/{id}/books/schedule")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "The accounting book's depreciation month by month and by year to the end of the asset's life")
    public ResponseEntity<ApiResponse<FinanceInsights.Schedule>> schedule(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Schedule retrieved successfully", HttpStatus.OK, insights.schedule(id)));
    }

    @GetMapping("/reports/finance/{type}")
    @PreAuthorize("@access.can('FINANCE_VIEW')")
    @Operation(summary = "Finance reports (schedule, depreciation, forecast, nbv-register, additions-disposals, capital-allowance, "
            + "revaluations, non-capitalised, reconciliation) as PDF or Excel (?format=pdf|xlsx&bookId=&from=&to=&branchId=&sector=&disposition=inline)")
    public ResponseEntity<byte[]> report(@PathVariable String type, @RequestParam(defaultValue = "pdf") String format,
                                         @RequestParam(required = false) @Nullable UUID bookId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                         @RequestParam(required = false) @Nullable UUID branchId,
                                         @RequestParam(required = false) @Nullable String sector,
                                         @RequestParam(required = false) @Nullable String disposition) {
        FinanceReports.File file = reports.report(type, format, bookId, from, to, branchId, sector);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(("inline".equalsIgnoreCase(disposition) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.fileName()).build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(file.bytes(), headers, HttpStatus.OK);
    }
}
