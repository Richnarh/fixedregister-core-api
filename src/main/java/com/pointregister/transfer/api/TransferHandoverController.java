package com.pointregister.transfer.api;

import com.pointregister.transfer.application.TransferHandoverService;
import com.pointregister.transfer.application.TransferService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** The hand-over of a transfer: the sender's scan out and the receiver's scan in (which completes it). */
@RestController
@NullMarked
@Tag(name = "Transfers")
public class TransferHandoverController {
    private final TransferHandoverService handover;

    public TransferHandoverController(TransferHandoverService handover) {
        this.handover = handover;
    }

    @PostMapping("/org-transfers/{id}/dispatch")
    @PreAuthorize("@access.can('TRANSFER_DISPATCH')")
    @Operation(summary = "Scan every asset out (by item or the code on it) and open the hand-over movement; the transfer goes in transit")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> dispatch(@PathVariable UUID id,
                                                                            @RequestBody TransferHandoverService.Dispatch request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer dispatched", HttpStatus.OK, handover.dispatch(id, request)));
    }

    @PostMapping("/org-transfers/{id}/receive")
    @PreAuthorize("@access.can('TRANSFER_RECEIVE')")
    @Operation(summary = "Scan assets in, or report them short or refused; the transfer completes when every asset has an "
            + "outcome (no lines: completes an immediate hand-over left accepted)")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> receive(@PathVariable UUID id,
                                                                           @RequestBody(required = false) TransferHandoverService.@Nullable Receipt request) {
        return ResponseEntity.ok(ApiResponse.success("Receipt recorded", HttpStatus.OK, handover.receive(id, request)));
    }

    @PostMapping("/org-transfers/{id}/files/{fileId}/retry")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The receiver copies a shared file that was not copied, now")
    public ResponseEntity<ApiResponse<TransferService.FileView>> retryFile(@PathVariable UUID id, @PathVariable UUID fileId) {
        return ResponseEntity.ok(ApiResponse.success("File copy retried", HttpStatus.OK, handover.retryFile(id, fileId)));
    }
}
