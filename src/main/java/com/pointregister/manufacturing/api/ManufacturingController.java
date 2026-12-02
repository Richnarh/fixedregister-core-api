package com.pointregister.manufacturing.api;

import com.pointregister.manufacturing.application.ManufacturingService;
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
 * The Manufacturing pack: machines by criticality (CRITICALITY, shared with Mining), cycle-based maintenance
 * (CYCLE_MAINTENANCE) and parts by machine (PARTS_BY_MACHINE). Each answers 404 FEATURE_NOT_ENABLED to an
 * organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Manufacturing")
public class ManufacturingController {
    private final ManufacturingService manufacturing;

    public ManufacturingController(ManufacturingService manufacturing) {
        this.manufacturing = manufacturing;
    }

    @GetMapping("/criticality")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Machines by criticality A, B, C over a period (?from=&to=, a month back by default; &branchId=&sector=): machines, down now, "
            + "open work orders, overdue planned work, breakdowns, availability %, MTBF and MTTR hours; the A machines needing attention")
    public ResponseEntity<ApiResponse<ManufacturingService.Criticality>> criticality(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Criticality retrieved successfully", HttpStatus.OK,
                manufacturing.criticality(from, to, branchId, sector)));
    }

    @GetMapping("/manufacturing/cycles")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The machines with a cycle counter (?branchId=&sector=&line=): last reading, cycles a day (30 days), and each counter "
            + "plan's next due point, cycles left, projected day and open work order; soonest due first")
    public ResponseEntity<ApiResponse<List<ManufacturingService.CycleMachine>>> cycles(@RequestParam(required = false) @Nullable UUID branchId,
                                                                                      @RequestParam(required = false) @Nullable String sector,
                                                                                      @RequestParam(required = false) @Nullable String line) {
        return ResponseEntity.ok(ApiResponse.success("Cycle counters retrieved successfully", HttpStatus.OK, manufacturing.cycles(branchId, sector, line)));
    }

    @GetMapping("/manufacturing/lines")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The production lines of the machines in scope (?branchId=&sector=), with how many machines each, for the filters")
    public ResponseEntity<ApiResponse<List<ManufacturingService.ProductionLine>>> lines(@RequestParam(required = false) @Nullable UUID branchId,
                                                                                       @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Production lines retrieved successfully", HttpStatus.OK, manufacturing.lines(branchId, sector)));
    }

    @PostMapping("/manufacturing/cycles")
    @PreAuthorize("@access.can('METER_READING_ENTER')")
    @Operation(summary = "A shift's counter readings {readings: [{assetId, value, readAt?}]} (at most 200), each saved on its own as a "
            + "cycle_count reading; answers what was saved, what was refused and why, and the work orders the plans raised. Send an "
            + "Idempotency-Key so a retried batch is not entered twice")
    public ResponseEntity<ApiResponse<ManufacturingService.CycleEntered>> enterCycles(@RequestBody ManufacturingService.CycleEntry request) {
        return ResponseEntity.ok(ApiResponse.success("Readings entered", HttpStatus.OK, manufacturing.enterCycles(request)));
    }

    @GetMapping("/machines/{id}/parts")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The machine's parts list with stock in reach and use in 12 months, and the compatible parts not on it yet")
    public ResponseEntity<ApiResponse<ManufacturingService.MachineParts>> machineParts(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Parts retrieved successfully", HttpStatus.OK, manufacturing.machineParts(id)));
    }

    @PostMapping("/machines/{id}/parts")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Put a part on the machine's list {partId, quantity?, position?, note?}")
    public ResponseEntity<ApiResponse<ManufacturingService.MachinePartLine>> addMachinePart(@PathVariable UUID id,
                                                                                           @RequestBody ManufacturingService.MachinePartIn request) {
        return new ResponseEntity<>(ApiResponse.success("Part listed", HttpStatus.CREATED, manufacturing.addMachinePart(id, request)), HttpStatus.CREATED);
    }

    @PatchMapping("/machines/{id}/parts/{lineId}")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Change a line of the machine's parts list {version, quantity, position, note}")
    public ResponseEntity<ApiResponse<ManufacturingService.MachinePartLine>> updateMachinePart(@PathVariable UUID id, @PathVariable UUID lineId,
                                                                                              @RequestBody ManufacturingService.MachinePartIn request) {
        return ResponseEntity.ok(ApiResponse.success("Part saved", HttpStatus.OK, manufacturing.updateMachinePart(id, lineId, request)));
    }

    @DeleteMapping("/machines/{id}/parts/{lineId}")
    @PreAuthorize("@access.can('PARTS_MANAGE')")
    @Operation(summary = "Take a part off the machine's list (?version=)")
    public ResponseEntity<ApiResponse<Void>> removeMachinePart(@PathVariable UUID id, @PathVariable UUID lineId,
                                                               @RequestParam(required = false) @Nullable Long version) {
        manufacturing.removeMachinePart(id, lineId, version);
        return ResponseEntity.ok(ApiResponse.success("Part taken off the list", HttpStatus.OK, null));
    }

    @GetMapping("/parts/{id}/machines")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The machines in reach that have this part on their list")
    public ResponseEntity<ApiResponse<List<ManufacturingService.PartMachine>>> partMachines(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Machines retrieved successfully", HttpStatus.OK, manufacturing.partMachines(id)));
    }
}
