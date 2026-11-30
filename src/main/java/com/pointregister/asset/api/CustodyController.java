package com.pointregister.asset.api;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.application.ConditionService;
import com.pointregister.asset.application.CustodyService;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.asset.domain.DamageReport;
import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Custody (assign, return, check out, check in), moves within a branch, condition and damage reports. */
@RestController
@NullMarked
@Tag(name = "Custody and condition")
public class CustodyController {
    private static final int MAX_PAGE_SIZE = 100;

    private final CustodyService custody;
    private final ConditionService condition;

    public CustodyController(CustodyService custody, ConditionService condition) {
        this.custody = custody;
        this.condition = condition;
    }

    // ---- custody

    @PostMapping("/assets/{id}/assign")
    @PreAuthorize("@access.can('CUSTODY_MANAGE')")
    @Operation(summary = "Assign the asset to a member until returned (send the asset's version; signatureMediaId optional)")
    public ResponseEntity<ApiResponse<CustodyService.Result>> assign(@PathVariable UUID id, @RequestBody CustodyService.HandOut request) {
        return ResponseEntity.ok(ApiResponse.success("Asset assigned", HttpStatus.OK, custody.assign(id, request)));
    }

    @PostMapping("/assets/{id}/return")
    @PreAuthorize("@access.can('CUSTODY_MANAGE')")
    @Operation(summary = "Take back an assigned asset (condition and status it comes back in, optional)")
    public ResponseEntity<ApiResponse<CustodyService.Result>> returnAsset(@PathVariable UUID id,
                                                                         @RequestBody CustodyService.TakeBack request) {
        return ResponseEntity.ok(ApiResponse.success("Asset returned", HttpStatus.OK, custody.returnAsset(id, request)));
    }

    @PostMapping("/assets/{id}/checkout")
    @PreAuthorize("@access.can('CUSTODY_MANAGE')")
    @Operation(summary = "Lend the asset to a member until dueAt")
    public ResponseEntity<ApiResponse<CustodyService.Result>> checkout(@PathVariable UUID id, @RequestBody CustodyService.HandOut request) {
        return ResponseEntity.ok(ApiResponse.success("Asset checked out", HttpStatus.OK, custody.checkout(id, request)));
    }

    @PostMapping("/assets/{id}/checkin")
    @PreAuthorize("@access.can('CUSTODY_MANAGE')")
    @Operation(summary = "Take back a checked-out asset")
    public ResponseEntity<ApiResponse<CustodyService.Result>> checkin(@PathVariable UUID id, @RequestBody CustodyService.TakeBack request) {
        return ResponseEntity.ok(ApiResponse.success("Asset checked in", HttpStatus.OK, custody.checkin(id, request)));
    }

    @GetMapping("/assets/{id}/custody")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Who has held the asset, newest first")
    public ResponseEntity<ApiResponse<List<CustodyService.CustodyView>>> history(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Custody retrieved successfully", HttpStatus.OK, custody.history(id)));
    }

    @GetMapping("/custody")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Assets held now (?membershipId=&kind=ASSIGNMENT|CHECKOUT&overdue=true&branchId=&sector=&page=&size=), soonest due first")
    public ResponseEntity<ApiResponse<PagedResult<CustodyService.CustodyView>>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) @Nullable UUID membershipId,
            @RequestParam(required = false) CustodyAssignment.@Nullable Kind kind,
            @RequestParam(defaultValue = "false") boolean overdue,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Custody retrieved successfully", HttpStatus.OK,
                custody.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), membershipId, kind, overdue, false, branchId, sector)));
    }

    @GetMapping("/custody/mine")
    @Operation(summary = "The assets I hold now")
    public ResponseEntity<ApiResponse<PagedResult<CustodyService.CustodyView>>> mine(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Custody retrieved successfully", HttpStatus.OK,
                custody.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), null, null, false, true)));
    }

    @PostMapping("/custody/{id}/acknowledge")
    @Operation(summary = "I acknowledge holding this asset (my own custody records only)")
    public ResponseEntity<ApiResponse<CustodyService.CustodyView>> acknowledge(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Acknowledged", HttpStatus.OK, custody.acknowledge(id)));
    }

    // ---- place and condition

    @PostMapping("/assets/{id}/move")
    @PreAuthorize("@access.can('MOVEMENT_CREATE')")
    @Operation(summary = "Move the asset to another location of its branch (one scan)")
    public ResponseEntity<ApiResponse<AssetService.AssetView>> move(@PathVariable UUID id, @RequestBody ConditionService.Move request) {
        return ResponseEntity.ok(ApiResponse.success("Asset moved", HttpStatus.OK, condition.move(id, request)));
    }

    @PostMapping("/assets/{id}/condition")
    @PreAuthorize("@access.can('CONDITION_REPORT')")
    @Operation(summary = "Record a new condition and/or status (allowed transitions only)")
    public ResponseEntity<ApiResponse<AssetService.AssetView>> changeCondition(@PathVariable UUID id,
                                                                              @RequestBody ConditionService.ConditionChange request) {
        return ResponseEntity.ok(ApiResponse.success("Condition recorded", HttpStatus.OK, condition.changeCondition(id, request)));
    }

    @PostMapping("/assets/{id}/damage-reports")
    @PreAuthorize("@access.can('CONDITION_REPORT')")
    @Operation(summary = "Report damage with evidence (mediaIds of uploaded files, at least one)")
    public ResponseEntity<ApiResponse<ConditionService.DamageView>> reportDamage(@PathVariable UUID id,
                                                                                @RequestBody ConditionService.NewDamage request) {
        return new ResponseEntity<>(ApiResponse.success("Damage reported", HttpStatus.CREATED, condition.reportDamage(id, request)),
                HttpStatus.CREATED);
    }

    @GetMapping("/assets/{id}/damage-reports")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The asset's damage reports, newest first")
    public ResponseEntity<ApiResponse<List<ConditionService.DamageView>>> damageReports(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Damage reports retrieved successfully", HttpStatus.OK, condition.damageReports(id)));
    }

    @GetMapping("/damage-reports")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Damage reports (?status=OPEN|RESOLVED, default OPEN; all=true for both; &severity=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<PagedResult<ConditionService.DamageView>>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) DamageReport.@Nullable Status status,
            @RequestParam(defaultValue = "false") boolean all,
            @RequestParam(required = false) DamageReport.@Nullable Severity severity,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Damage reports retrieved successfully", HttpStatus.OK,
                condition.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, all, severity, branchId, sector)));
    }

    @GetMapping("/damage-reports/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One damage report")
    public ResponseEntity<ApiResponse<ConditionService.DamageView>> damageReport(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Damage report retrieved successfully", HttpStatus.OK, condition.damageReport(id)));
    }

    @PostMapping("/damage-reports/{id}/resolve")
    @PreAuthorize("@access.can('CONDITION_REPORT')")
    @Operation(summary = "Resolve damage: repaired, claimed, written off or no action (send the report's version)")
    public ResponseEntity<ApiResponse<ConditionService.DamageView>> resolve(@PathVariable UUID id,
                                                                           @RequestBody ConditionService.Resolve request) {
        return ResponseEntity.ok(ApiResponse.success("Damage resolved", HttpStatus.OK, condition.resolve(id, request)));
    }
}
