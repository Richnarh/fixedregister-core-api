package com.pointregister.biological.api;

import com.pointregister.biological.application.BiologicalService;
import com.pointregister.biological.domain.BioGroup;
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

/** Biological assets (IAS 41): groups, their movements, counts and valuations. */
@RestController
@NullMarked
@Tag(name = "Biological assets")
public class BiologicalController {
    private final BiologicalService bio;

    public BiologicalController(BiologicalService bio) {
        this.bio = bio;
    }

    @GetMapping("/biological-groups")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Groups in reach, by code (?kind=&status=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<List<BiologicalService.GroupView>>> groups(@RequestParam(required = false) BioGroup.@Nullable Kind kind,
            @RequestParam(required = false) BioGroup.@Nullable Status status, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Groups retrieved successfully", HttpStatus.OK, bio.groups(kind, status, branchId, sector)));
    }

    @GetMapping("/biological-groups/summary")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Each group's quantity reconciled by movement kind, its value and gain or loss over the period (?from=&to=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<List<BiologicalService.Summary>>> summary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Summary retrieved successfully", HttpStatus.OK, bio.summary(from, to, branchId, sector)));
    }

    @GetMapping("/biological-groups/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One group: its quantity, last valuation and fair value")
    public ResponseEntity<ApiResponse<BiologicalService.GroupView>> group(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Group retrieved successfully", HttpStatus.OK, bio.group(id)));
    }

    @PostMapping("/biological-groups")
    @PreAuthorize("@access.can('BIOLOGICAL_MANAGE')")
    @Operation(summary = "A group {code, name, kind, branchId, unit?, species?, locationId?, sectorCode?, startedOn?, openingQuantity?, openingValue?, note?}")
    public ResponseEntity<ApiResponse<BiologicalService.GroupView>> create(@RequestBody BiologicalService.GroupIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Group created", HttpStatus.CREATED, bio.createGroup(request)));
    }

    @PatchMapping("/biological-groups/{id}")
    @PreAuthorize("@access.can('BIOLOGICAL_MANAGE')")
    @Operation(summary = "Change a group {version, ...; status CLOSED once it holds nothing}")
    public ResponseEntity<ApiResponse<BiologicalService.GroupView>> update(@PathVariable UUID id, @RequestBody BiologicalService.GroupIn request) {
        return ResponseEntity.ok(ApiResponse.success("Group updated", HttpStatus.OK, bio.updateGroup(id, request)));
    }

    @GetMapping("/biological-groups/{id}/movements")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The group's movements, newest first (?from=&to=)")
    public ResponseEntity<ApiResponse<List<BiologicalService.MovementView>>> movements(@PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success("Movements retrieved successfully", HttpStatus.OK, bio.movements(id, from, to)));
    }

    @PostMapping("/biological-groups/{id}/movements")
    @PreAuthorize("@access.can('BIOLOGICAL_MANAGE')")
    @Operation(summary = "A movement {kind (BIRTH, PURCHASE, DEATH, SALE, CULL, HARVEST, TRANSFER_OUT), quantity, movedOn?, unitPrice?, amount?, "
            + "counterparty?, reason?, toGroupId (a transfer)}")
    public ResponseEntity<ApiResponse<List<BiologicalService.MovementView>>> move(@PathVariable UUID id, @RequestBody BiologicalService.MoveIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Movement recorded", HttpStatus.CREATED, bio.move(id, request)));
    }

    @GetMapping("/biological-groups/{id}/counts")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The group's counts, newest first")
    public ResponseEntity<ApiResponse<List<BiologicalService.CountView>>> counts(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Counts retrieved successfully", HttpStatus.OK, bio.counts(id)));
    }

    @PostMapping("/biological-groups/{id}/counts")
    @PreAuthorize("@access.can('BIOLOGICAL_MANAGE')")
    @Operation(summary = "A count {counted, countedOn?, note?}; a difference adjusts the quantity")
    public ResponseEntity<ApiResponse<BiologicalService.CountView>> count(@PathVariable UUID id, @RequestBody BiologicalService.CountIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Count recorded", HttpStatus.CREATED, bio.count(id, request)));
    }

    @GetMapping("/biological-groups/{id}/valuations")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The group's valuations, newest first")
    public ResponseEntity<ApiResponse<List<BiologicalService.ValuationView>>> valuations(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Valuations retrieved successfully", HttpStatus.OK, bio.valuations(id)));
    }

    @PostMapping("/biological-groups/{id}/valuations")
    @PreAuthorize("@access.can('BIOLOGICAL_VALUE')")
    @Operation(summary = "Value the group {pricePerUnit, costToSellPercent?, valuedOn?, source?, note?} at fair value less costs to sell")
    public ResponseEntity<ApiResponse<BiologicalService.ValuationView>> value(@PathVariable UUID id, @RequestBody BiologicalService.ValueIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Valuation recorded", HttpStatus.CREATED, bio.value(id, request)));
    }
}
