package com.pointregister.access.api;

import com.pointregister.access.application.SupportGrantService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@NullMarked
@Tag(name = "Support access")
@RequestMapping("/support-grants")
public class SupportGrantController {
    private final SupportGrantService grants;

    public SupportGrantController(SupportGrantService grants) {
        this.grants = grants;
    }

    public record CreateRequest(int durationHours, @NotBlank @Size(max = 500) String reason, @Nullable String access,
                                @Nullable UUID platformAdminId) {
    }

    @GetMapping
    @PreAuthorize("@access.can('SUPPORT_ACCESS_GRANT')")
    @Operation(summary = "Support grants, newest first (?active=true for the live ones)")
    public ResponseEntity<ApiResponse<List<SupportGrantService.GrantView>>> list(@RequestParam(defaultValue = "false") boolean active) {
        return ResponseEntity.ok(ApiResponse.success("Support grants retrieved", HttpStatus.OK, grants.list(active)));
    }

    @GetMapping("/active")
    @Operation(summary = "Live support grants, for the banner every member sees")
    public ResponseEntity<ApiResponse<List<SupportGrantService.GrantView>>> active() {
        return ResponseEntity.ok(ApiResponse.success("Live support grants", HttpStatus.OK, grants.list(true)));
    }

    @PostMapping
    @PreAuthorize("@access.can('SUPPORT_ACCESS_GRANT')")
    @Operation(summary = "Grant support access: 1 to 72 hours, a reason, READ or WRITE (needs a recent sign-in)")
    public ResponseEntity<ApiResponse<SupportGrantService.GrantView>> create(@Valid @RequestBody CreateRequest request) {
        return new ResponseEntity<>(ApiResponse.success("Support access granted", HttpStatus.CREATED,
                grants.create(new SupportGrantService.GrantRequest(request.durationHours(), request.reason(), request.access(),
                        request.platformAdminId()))), HttpStatus.CREATED);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.can('SUPPORT_ACCESS_GRANT')")
    @Operation(summary = "Revoke a support grant at once")
    public ResponseEntity<ApiResponse<Void>> revoke(@PathVariable UUID id) {
        grants.revoke(id);
        return ResponseEntity.ok(ApiResponse.success("Support access revoked", HttpStatus.OK, null));
    }
}
