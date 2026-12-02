package com.pointregister.inspection.api;

import com.pointregister.factory.Pagination;
import com.pointregister.inspection.application.InspectionService;
import com.pointregister.inspection.domain.Inspection;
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

/** Inspection checklists and inspections with photos. */
@RestController
@NullMarked
@Tag(name = "Inspections")
public class InspectionController {
    private static final int MAX_PAGE_SIZE = 100;

    private final InspectionService inspections;

    public InspectionController(InspectionService inspections) {
        this.inspections = inspections;
    }

    @GetMapping("/inspection-templates")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Checklists by name (?kind=&active=)")
    public ResponseEntity<ApiResponse<List<InspectionService.TemplateView>>> templates(@RequestParam(required = false) @Nullable String kind,
                                                                                      @RequestParam(required = false) @Nullable Boolean active) {
        return ResponseEntity.ok(ApiResponse.success("Checklists retrieved successfully", HttpStatus.OK, inspections.templates(kind, active)));
    }

    @GetMapping("/inspection-templates/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One checklist with its items")
    public ResponseEntity<ApiResponse<InspectionService.TemplateView>> template(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Checklist retrieved successfully", HttpStatus.OK, inspections.template(id)));
    }

    @PostMapping("/inspection-templates")
    @PreAuthorize("@access.can('INSPECTION_MANAGE')")
    @Operation(summary = "A checklist {name, kind, sectorCode?, categoryId?, items: [{key, label, type (CHECK, PASS_FAIL, NUMBER, TEXT, CHOICE, PHOTO), "
            + "required?, photoRequired?, options?, failValues?, unit?, min?, max?, raiseFault?}]}")
    public ResponseEntity<ApiResponse<InspectionService.TemplateView>> createTemplate(@RequestBody InspectionService.TemplateIn request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Checklist created", HttpStatus.CREATED, inspections.createTemplate(request)));
    }

    @PatchMapping("/inspection-templates/{id}")
    @PreAuthorize("@access.can('INSPECTION_MANAGE')")
    @Operation(summary = "Change a checklist {version, ...}; inspections already begun keep their copy")
    public ResponseEntity<ApiResponse<InspectionService.TemplateView>> updateTemplate(@PathVariable UUID id,
                                                                                     @RequestBody InspectionService.TemplateIn request) {
        return ResponseEntity.ok(ApiResponse.success("Checklist updated", HttpStatus.OK, inspections.updateTemplate(id, request)));
    }

    @GetMapping("/inspections")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Inspections in reach, newest first (?status=&result=&kind=&templateId=&assetId=&contextType=&contextId=&branchId=&sector="
            + "&from=&to=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<InspectionService.InspectionView>>> list(
            @RequestParam(required = false) Inspection.@Nullable Status status, @RequestParam(required = false) Inspection.@Nullable Result result,
            @RequestParam(required = false) @Nullable String kind, @RequestParam(required = false) @Nullable UUID templateId,
            @RequestParam(required = false) @Nullable UUID assetId, @RequestParam(required = false) @Nullable String contextType,
            @RequestParam(required = false) @Nullable UUID contextId, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Inspections retrieved successfully", HttpStatus.OK,
                inspections.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, result, kind, templateId, assetId, contextType, contextId,
                        branchId, sector, from, to)));
    }

    @GetMapping("/inspections/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One inspection: its items, answers with photos, what is still missing, and its result")
    public ResponseEntity<ApiResponse<InspectionService.InspectionView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Inspection retrieved successfully", HttpStatus.OK, inspections.get(id)));
    }

    @PostMapping("/inspections")
    @PreAuthorize("@access.can('INSPECTION_PERFORM')")
    @Operation(summary = "Begin an inspection {templateId, one of assetId, locationId, featureId; contextType?, contextId?}")
    public ResponseEntity<ApiResponse<InspectionService.InspectionView>> start(@RequestBody InspectionService.StartIn request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Inspection begun", HttpStatus.CREATED, inspections.start(request)));
    }

    @PutMapping("/inspections/{id}/answers")
    @PreAuthorize("@access.can('INSPECTION_PERFORM')")
    @Operation(summary = "Record answers {answers: [{key, value?, note?, mediaIds?}]}; an item answered again: the latest stands")
    public ResponseEntity<ApiResponse<InspectionService.InspectionView>> answer(@PathVariable UUID id, @RequestBody InspectionService.Answers request) {
        return ResponseEntity.ok(ApiResponse.success("Answers recorded", HttpStatus.OK, inspections.answer(id, request)));
    }

    @PostMapping("/inspections/{id}/complete")
    @PreAuthorize("@access.can('INSPECTION_PERFORM')")
    @Operation(summary = "Complete {version, note?, lat?, lng?}: PASS, or FAIL when an item failed (failed items marked raiseFault report a fault)")
    public ResponseEntity<ApiResponse<InspectionService.InspectionView>> complete(@PathVariable UUID id,
                                                                                 @RequestBody InspectionService.Complete request) {
        return ResponseEntity.ok(ApiResponse.success("Inspection completed", HttpStatus.OK, inspections.complete(id, request)));
    }

    @PostMapping("/inspections/{id}/cancel")
    @PreAuthorize("@access.can('INSPECTION_PERFORM')")
    @Operation(summary = "Cancel an inspection under way {note?}")
    public ResponseEntity<ApiResponse<InspectionService.InspectionView>> cancel(@PathVariable UUID id,
                                                                               @RequestBody(required = false) InspectionService.@Nullable Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Inspection cancelled", HttpStatus.OK, inspections.cancel(id, request)));
    }
}
