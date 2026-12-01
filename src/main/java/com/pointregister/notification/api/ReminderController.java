package com.pointregister.notification.api;

import com.pointregister.notification.application.RenewalService;
import com.pointregister.notification.application.TrackedDateService;
import com.pointregister.notification.application.TrackedFields;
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

/** Tracked dates (the Renewals page), renewals, reminder rules, and which date fields are tracked. */
@RestController
@NullMarked
@Tag(name = "Reminders")
public class ReminderController {
    private final TrackedDateService tracked;
    private final RenewalService renewals;
    private final TrackedFields fields;

    public ReminderController(TrackedDateService tracked, RenewalService renewals, TrackedFields fields) {
        this.tracked = tracked;
        this.renewals = renewals;
        this.fields = fields;
    }

    @GetMapping("/tracked-dates")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Dates due up to ?to= (default 90 days ahead), overdue included (?from=&branchId=&kind=&sector=)")
    public ResponseEntity<ApiResponse<List<TrackedDateService.TrackedView>>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String kind,
            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Tracked dates retrieved successfully", HttpStatus.OK, tracked.list(from, to, branchId, kind, sector)));
    }

    @PostMapping("/tracked-dates/{id}/renew")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "Record a renewal: the new date and its evidence; reminders start again for it")
    public ResponseEntity<ApiResponse<TrackedDateService.TrackedView>> renew(@PathVariable UUID id, @RequestBody RenewalService.Renewal request) {
        return ResponseEntity.ok(ApiResponse.success("Renewed", HttpStatus.OK, renewals.renew(id, request)));
    }

    @GetMapping("/organisation/reminder-rules")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "Reminder rules per kind (and category)")
    public ResponseEntity<ApiResponse<List<TrackedDateService.RuleView>>> rules() {
        return ResponseEntity.ok(ApiResponse.success("Rules retrieved successfully", HttpStatus.OK, tracked.rules()));
    }

    @PostMapping("/organisation/reminder-rules")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "A rule for a kind ('*' for all; optionally a category): offsets, overdue repeat, recipients, escalation, custodian channels")
    public ResponseEntity<ApiResponse<TrackedDateService.RuleView>> createRule(@RequestBody TrackedDateService.RuleIn request) {
        return new ResponseEntity<>(ApiResponse.success("Rule created", HttpStatus.CREATED, tracked.saveRule(null, request)), HttpStatus.CREATED);
    }

    @PatchMapping("/organisation/reminder-rules/{id}")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "Change a rule (only the values sent)")
    public ResponseEntity<ApiResponse<TrackedDateService.RuleView>> updateRule(@PathVariable UUID id, @RequestBody TrackedDateService.RuleIn request) {
        return ResponseEntity.ok(ApiResponse.success("Rule saved", HttpStatus.OK, tracked.saveRule(id, request)));
    }

    public record Tracked(@Nullable Boolean tracked) {
    }

    @GetMapping("/organisation/tracked-fields")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "The organisation's date fields and whether each is tracked")
    public ResponseEntity<ApiResponse<List<TrackedFields.FieldView>>> trackedFields() {
        return ResponseEntity.ok(ApiResponse.success("Fields retrieved successfully", HttpStatus.OK, fields.list()));
    }

    @PutMapping("/organisation/tracked-fields/{fieldId}")
    @PreAuthorize("@access.can('REMINDER_MANAGE')")
    @Operation(summary = "Track a date field (insurance, roadworthy, warranty...) or stop tracking it")
    public ResponseEntity<ApiResponse<TrackedFields.FieldView>> setTracked(@PathVariable UUID fieldId, @RequestBody Tracked request) {
        return ResponseEntity.ok(ApiResponse.success("Saved", HttpStatus.OK, fields.set(fieldId, Boolean.TRUE.equals(request.tracked()))));
    }
}
