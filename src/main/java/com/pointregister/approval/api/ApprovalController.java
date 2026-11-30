package com.pointregister.approval.api;

import com.pointregister.approval.application.ApprovalService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Who approves movements and exits, and the steps waiting for the signed-in member. Decisions are made on the request. */
@RestController
@NullMarked
@Tag(name = "Approvals")
public class ApprovalController {
    private final ApprovalService approvals;

    public ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping("/approval-rules")
    @PreAuthorize("@access.can('APPROVAL_RULE_MANAGE') or @access.can('MOVEMENT_APPROVE') or @access.can('EXIT_APPROVE')")
    @Operation(summary = "The approval rules (inactive ones too, flagged)")
    public ResponseEntity<ApiResponse<List<ApprovalService.RuleView>>> rules() {
        return ResponseEntity.ok(ApiResponse.success("Approval rules retrieved successfully", HttpStatus.OK, approvals.rules()));
    }

    @PostMapping("/approval-rules")
    @PreAuthorize("@access.can('APPROVAL_RULE_MANAGE')")
    @Operation(summary = "Add a rule: requests of a subject (and kind) worth at least minValue need a step at a level")
    public ResponseEntity<ApiResponse<ApprovalService.RuleView>> create(@RequestBody ApprovalService.NewRule request) {
        return new ResponseEntity<>(ApiResponse.success("Approval rule created", HttpStatus.CREATED, approvals.create(request)),
                HttpStatus.CREATED);
    }

    @PatchMapping("/approval-rules/{id}")
    @PreAuthorize("@access.can('APPROVAL_RULE_MANAGE')")
    @Operation(summary = "Change a rule's minimum, level, approver role or description, or switch it off (send the version read)")
    public ResponseEntity<ApiResponse<ApprovalService.RuleView>> update(@PathVariable UUID id,
                                                                        @RequestBody ApprovalService.RuleChange request) {
        return ResponseEntity.ok(ApiResponse.success("Approval rule updated", HttpStatus.OK, approvals.update(id, request)));
    }

    @GetMapping("/approvals/waiting")
    @PreAuthorize("@access.can('MOVEMENT_APPROVE') or @access.can('EXIT_APPROVE')")
    @Operation(summary = "The approval steps waiting for me: every request I may decide at a branch I reach, whatever the "
            + "active branch and sector, each with its branches and sectors (optional filters ?branchId= and ?sector=)")
    public ResponseEntity<ApiResponse<List<ApprovalService.StepView>>> waiting(
            @RequestParam(required = false) @org.jspecify.annotations.Nullable UUID branchId,
            @RequestParam(required = false) @org.jspecify.annotations.Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Approvals retrieved successfully", HttpStatus.OK,
                approvals.waitingForMe(branchId, sector)));
    }
}
