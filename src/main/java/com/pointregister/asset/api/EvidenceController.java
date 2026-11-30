package com.pointregister.asset.api;

import com.pointregister.asset.application.EvidenceService;
import com.pointregister.media.application.MediaService;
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

/** Required-evidence rules, an asset's evidence status, and attaching evidence to a ledger event. */
@RestController
@NullMarked
@Tag(name = "Assets")
public class EvidenceController {
    private final EvidenceService evidence;

    public EvidenceController(EvidenceService evidence) {
        this.evidence = evidence;
    }

    public record EvidenceRequest(@Nullable UUID eventId, @Nullable UUID mediaId) {
    }

    @GetMapping("/evidence-rules")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The required-evidence rules (inactive ones too, flagged)")
    public ResponseEntity<ApiResponse<List<EvidenceService.RuleView>>> rules() {
        return ResponseEntity.ok(ApiResponse.success("Evidence rules retrieved successfully", HttpStatus.OK, evidence.rules()));
    }

    @PostMapping("/evidence-rules")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Add a rule: events of a type (registered, updated, assigned, damage reported, disposed ...) need at least minCount locked files (of a kind)")
    public ResponseEntity<ApiResponse<EvidenceService.RuleView>> create(@RequestBody EvidenceService.NewRule request) {
        return new ResponseEntity<>(ApiResponse.success("Evidence rule created", HttpStatus.CREATED, evidence.create(request)),
                HttpStatus.CREATED);
    }

    @PatchMapping("/evidence-rules/{id}")
    @PreAuthorize("@access.can('CATEGORY_MANAGE')")
    @Operation(summary = "Change a rule's kind, count or description, or switch it off (send the version read)")
    public ResponseEntity<ApiResponse<EvidenceService.RuleView>> update(@PathVariable UUID id,
                                                                        @RequestBody EvidenceService.RuleChange request) {
        return ResponseEntity.ok(ApiResponse.success("Evidence rule updated", HttpStatus.OK, evidence.update(id, request)));
    }

    @GetMapping("/evidence/missing")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Assets with an event whose required evidence is missing (?sector=&branchId=&page=&size=), by name")
    public ResponseEntity<ApiResponse<com.pointregister.records.PagedResult<com.pointregister.asset.application.AssetService.AssetView>>> missing(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) @Nullable String sector, @RequestParam(required = false) @Nullable UUID branchId) {
        return ResponseEntity.ok(ApiResponse.success("Assets retrieved successfully", HttpStatus.OK,
                evidence.missing(com.pointregister.factory.Pagination.pageRequest(page, size, 100), sector, branchId)));
    }

    @GetMapping("/assets/{id}/evidence")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Event by event, the evidence the rules ask for and whether it is there")
    public ResponseEntity<ApiResponse<EvidenceService.AssetEvidence>> status(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Evidence retrieved successfully", HttpStatus.OK, evidence.status(id)));
    }

    @PostMapping("/evidence")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Attach an uploaded file to a ledger event as evidence (locked)")
    public ResponseEntity<ApiResponse<MediaService.MediaView>> attach(@RequestBody EvidenceRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Evidence attached", HttpStatus.OK, evidence.attach(request.eventId(), request.mediaId())));
    }
}
