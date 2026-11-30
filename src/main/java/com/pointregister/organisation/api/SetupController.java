package com.pointregister.organisation.api;

import com.pointregister.organisation.application.SetupService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** The "complete your setup" wizard and banner. */
@RestController
@NullMarked
@Tag(name = "Setup")
@RequestMapping("/setup")
public class SetupController {
    private final SetupService setup;

    public SetupController(SetupService setup) {
        this.setup = setup;
    }

    public record StepRequest(@NotNull SetupService.StepState state) {
    }

    @GetMapping("/progress")
    @Operation(summary = "The setup steps of this person (and of the organisation, for Owners and Admins), with percent done")
    public ResponseEntity<ApiResponse<SetupService.Progress>> progress() {
        return ResponseEntity.ok(ApiResponse.success("Setup progress retrieved", HttpStatus.OK, setup.progress()));
    }

    @PutMapping("/steps/{key}")
    @Operation(summary = "Skip a step (SKIPPED), resume it (OPEN), or confirm the branch review (DONE, branches only)")
    public ResponseEntity<ApiResponse<SetupService.Progress>> step(@PathVariable String key, @Valid @RequestBody StepRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Setup progress saved", HttpStatus.OK, setup.update(key, request.state())));
    }
}
