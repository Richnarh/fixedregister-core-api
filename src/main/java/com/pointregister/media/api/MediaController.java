package com.pointregister.media.api;

import com.pointregister.media.application.MediaService;
import com.pointregister.media.application.MediaService.Download;
import com.pointregister.media.application.MediaService.MediaView;
import com.pointregister.media.domain.Media;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Photos, short videos and documents: upload (ticket, then confirm), read through short-lived links, caption, remove.
 * Attaching to an asset or an asset event is done by the asset register's own endpoints.
 */
@RestController
@NullMarked
@Tag(name = "Media")
@RequestMapping("/media")
public class MediaController {
    /** Whoever adds files: to assets, or as evidence of a custody, condition, damage, exit or movement step. */
    private static final String UPLOADER = "@access.can('ASSET_CREATE') or @access.can('ASSET_EDIT') or @access.can('CUSTODY_MANAGE')"
            + " or @access.can('CONDITION_REPORT') or @access.can('EXIT_REQUEST') or @access.can('MOVEMENT_DISPATCH')"
            + " or @access.can('MOVEMENT_RECEIVE')"
            // the evidence of the later phases: faults and work orders, contracts, transfers, value adjustments, disposals
            + " or @access.can('FAULT_REPORT') or @access.can('WORK_ORDER_CREATE') or @access.can('WORK_ORDER_EXECUTE')"
            + " or @access.can('VENDOR_CONTRACT_MANAGE') or @access.can('TRANSFER_CREATE') or @access.can('TRANSFER_ACCEPT')"
            + " or @access.can('VALUE_ADJUST') or @access.can('DISPOSAL_REQUEST') or @access.can('DISPOSAL_EXECUTE')"
            // Phase 9: inspection photos
            + " or @access.can('INSPECTION_PERFORM')"
            // the Real Estate pack's document vault
            + " or @access.can('PROPERTY_MANAGE')";
    /** Who may open a file: the record it is on decides (MediaTargets), so any of the views that show files. */
    private static final String VIEWER = "@access.can('ASSET_VIEW') or @access.can('PROPERTY_VIEW')";

    private final MediaService media;
    private final com.pointregister.identity.application.UsageLimits limits;

    public MediaController(MediaService media, com.pointregister.identity.application.UsageLimits limits) {
        this.media = media;
        this.limits = limits;
    }

    public record UploadRequest(@NotNull Media.Kind kind, @NotBlank @Size(max = 100) String contentType, @Positive long size) {
    }

    /** {@code sha256}: optional, the client's SHA-256 of the file in hex; the stored bytes must match it. */
    public record ConfirmRequest(@NotNull Media.Kind kind, @NotBlank @Size(max = 300) String key,
                                 @Nullable @Size(max = 300) String fileName, @Nullable @Size(max = 500) String caption,
                                 @Nullable @Size(max = 64) String sha256) {
    }

    public record CaptionRequest(@Nullable @Size(max = 500) String caption, @Nullable Long version) {
    }

    @PostMapping("/upload-url")
    @PreAuthorize(UPLOADER)
    @Operation(summary = "A pre-signed upload: photo (PNG, JPG, WebP, HEIC, 15 MB), video (MP4, MOV, 25 MB) or document (PDF, PNG, JPG, 20 MB); then POST /media")
    public ResponseEntity<ApiResponse<Uploads.Ticket>> uploadUrl(@Valid @RequestBody UploadRequest request) {
        limits.upload();
        return ResponseEntity.ok(ApiResponse.success("Upload the file to the URL", HttpStatus.OK,
                media.ticket(request.kind(), request.contentType(), request.size())));
    }

    @PostMapping
    @PreAuthorize(UPLOADER)
    @Operation(summary = "Confirm an uploaded file: checks its type, size and checksum and records it, unattached")
    public ResponseEntity<ApiResponse<MediaView>> confirm(@Valid @RequestBody ConfirmRequest request) {
        limits.upload();
        return new ResponseEntity<>(ApiResponse.success("File saved", HttpStatus.CREATED,
                media.confirm(request.kind(), request.key(), request.fileName(), request.caption(), request.sha256())),
                HttpStatus.CREATED);
    }

    @GetMapping("/unattached")
    @PreAuthorize(UPLOADER)
    @Operation(summary = "Your uploaded files not attached to anything yet")
    public ResponseEntity<ApiResponse<List<MediaView>>> unattached() {
        return ResponseEntity.ok(ApiResponse.success("Files retrieved successfully", HttpStatus.OK, media.unattached()));
    }

    @GetMapping("/{id}")
    @PreAuthorize(VIEWER)
    @Operation(summary = "A file's details")
    public ResponseEntity<ApiResponse<MediaView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("File retrieved successfully", HttpStatus.OK, media.get(id)));
    }

    @GetMapping("/{id}/download-url")
    @PreAuthorize(VIEWER)
    @Operation(summary = "A link to read the file, valid for five minutes")
    public ResponseEntity<ApiResponse<Download>> downloadUrl(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Download link created", HttpStatus.OK, media.downloadUrl(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize(UPLOADER)
    @Operation(summary = "Change the caption (not for a locked file; send the version read)")
    public ResponseEntity<ApiResponse<MediaView>> caption(@PathVariable UUID id, @Valid @RequestBody CaptionRequest request) {
        return ResponseEntity.ok(ApiResponse.success("File updated", HttpStatus.OK,
                media.updateCaption(id, request.caption(), request.version())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(UPLOADER)
    @Operation(summary = "Remove a file that is not locked (?version=, the version read)")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id, @RequestParam(required = false) @Nullable Long version) {
        media.delete(id, version);
        return ResponseEntity.ok(ApiResponse.success("File removed", HttpStatus.OK, null));
    }
}
