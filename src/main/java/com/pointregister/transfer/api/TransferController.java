package com.pointregister.transfer.api;

import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.transfer.application.TransferReceiving;
import com.pointregister.transfer.application.TransferService;
import com.pointregister.transfer.application.TransferSettingsService;
import com.pointregister.transfer.domain.OrgTransfer;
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

/** Transfers between organisations: the directory, the settings, and both sides of a transfer up to acceptance. */
@RestController
@NullMarked
@Tag(name = "Transfers")
public class TransferController {
    private static final int MAX_PAGE_SIZE = 100;

    private final TransferService transfers;
    private final TransferReceiving receiving;
    private final TransferSettingsService settings;

    public TransferController(TransferService transfers, TransferReceiving receiving, TransferSettingsService settings) {
        this.transfers = transfers;
        this.receiving = receiving;
        this.settings = settings;
    }

    // ---- the directory and settings

    @GetMapping("/organisations/lookup")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "A verified organisation by its exact code (?code=ORG-7F3K92)")
    public ResponseEntity<ApiResponse<TransferSettingsService.OrgCard>> lookup(@RequestParam(required = false) @Nullable String code) {
        return ResponseEntity.ok(ApiResponse.success("Organisation found", HttpStatus.OK, settings.lookup(code)));
    }

    @GetMapping("/organisations/directory")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "Verified organisations listed in the directory whose name holds q (2 characters or more)")
    public ResponseEntity<ApiResponse<List<TransferSettingsService.OrgCard>>> directory(@RequestParam(required = false) @Nullable String q) {
        return ResponseEntity.ok(ApiResponse.success("Organisations retrieved successfully", HttpStatus.OK, settings.directory(q)));
    }

    @GetMapping("/organisation/transfer-settings")
    @PreAuthorize("@access.can('TRANSFER_SETTINGS') or @access.can('TRANSFER_VIEW')")
    @Operation(summary = "Approvers required, value threshold, expiry days, directory listing, and whether the organisation is verified")
    public ResponseEntity<ApiResponse<TransferSettingsService.SettingsView>> settings() {
        return ResponseEntity.ok(ApiResponse.success("Settings retrieved successfully", HttpStatus.OK, settings.settings()));
    }

    @PutMapping("/organisation/transfer-settings")
    @PreAuthorize("@access.can('TRANSFER_SETTINGS')")
    @Operation(summary = "Change the transfer settings (send the version read once saved)")
    public ResponseEntity<ApiResponse<TransferSettingsService.SettingsView>> updateSettings(
            @RequestBody TransferSettingsService.SettingsChange request) {
        return ResponseEntity.ok(ApiResponse.success("Settings saved", HttpStatus.OK, settings.update(request)));
    }

    // ---- transfers

    @GetMapping("/org-transfers")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "Outgoing (box=outbox, the default) or incoming (box=inbox) transfers (?status=&branchId=&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<TransferService.TransferView>>> list(
            @RequestParam(defaultValue = "outbox") String box, @RequestParam(required = false) OrgTransfer.@Nullable Status status,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Transfers retrieved successfully", HttpStatus.OK,
                transfers.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), box, status, branchId, sector)));
    }

    @PostMapping("/org-transfers")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "A draft transfer to another verified organisation")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> create(@RequestBody TransferService.NewTransfer request) {
        return new ResponseEntity<>(ApiResponse.success("Transfer created", HttpStatus.CREATED, transfers.create(request)), HttpStatus.CREATED);
    }

    @GetMapping("/org-transfers/{id}")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The transfer as the caller's side sees it")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Transfer retrieved successfully", HttpStatus.OK, transfers.get(id)));
    }

    @PatchMapping("/org-transfers/{id}")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "Change a draft (or a transfer the receiver asked to change); send the version read")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> update(@PathVariable UUID id,
                                                                          @RequestBody TransferService.TransferChange request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer updated", HttpStatus.OK, transfers.update(id, request)));
    }

    @GetMapping("/org-transfers/{id}/items")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The sender's items with their assets, what is shared and the files (sender only)")
    public ResponseEntity<ApiResponse<List<TransferService.SenderItem>>> items(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Items retrieved successfully", HttpStatus.OK, transfers.senderItems(id)));
    }

    @PutMapping("/org-transfers/{id}/items")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "Set the assets, their price shares and what is shared of each (replaces the items)")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> setItems(@PathVariable UUID id,
                                                                            @RequestBody TransferService.Items request) {
        return ResponseEntity.ok(ApiResponse.success("Items saved", HttpStatus.OK, transfers.setItems(id, request)));
    }

    @PostMapping("/org-transfers/{id}/submit")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "Send for the sender's approval; the assets are locked")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> submit(@PathVariable UUID id,
                                                                          @RequestBody TransferService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer submitted", HttpStatus.OK, transfers.submit(id, request)));
    }

    @PostMapping("/org-transfers/{id}/approve")
    @PreAuthorize("@access.can('TRANSFER_APPROVE')")
    @Operation(summary = "Approve (the last approval needed sends it to the receiver)")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> approve(@PathVariable UUID id,
                                                                           @RequestBody TransferService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer approved", HttpStatus.OK, transfers.approve(id, request)));
    }

    @PostMapping("/org-transfers/{id}/decline")
    @PreAuthorize("@access.can('TRANSFER_APPROVE')")
    @Operation(summary = "Decline with a note: back to draft")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> decline(@PathVariable UUID id,
                                                                           @RequestBody TransferService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer declined", HttpStatus.OK, transfers.decline(id, request)));
    }

    @PostMapping("/org-transfers/{id}/cancel")
    @PreAuthorize("@access.can('TRANSFER_CREATE')")
    @Operation(summary = "Cancel (before acceptance; after acceptance only with agreed: true and the reason)")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> cancel(@PathVariable UUID id,
                                                                          @RequestBody TransferService.Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer cancelled", HttpStatus.OK, transfers.cancel(id, request)));
    }

    @GetMapping("/org-transfers/{id}/events")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The timeline the caller's side may see")
    public ResponseEntity<ApiResponse<List<TransferService.EventView>>> events(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Events retrieved successfully", HttpStatus.OK, transfers.events(id)));
    }

    // ---- the receiver

    @GetMapping("/org-transfers/{id}/preview")
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The receiver's view: each item's snapshot and mapping, and the shared files (receiver only)")
    public ResponseEntity<ApiResponse<TransferReceiving.Preview>> preview(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Preview retrieved successfully", HttpStatus.OK, receiving.preview(id)));
    }

    @PutMapping("/org-transfers/{id}/mapping")
    @PreAuthorize("@access.can('TRANSFER_ACCEPT')")
    @Operation(summary = "The receiving branch and, per item, the category, location, code (typed or generated) and cost")
    public ResponseEntity<ApiResponse<TransferReceiving.Preview>> map(@PathVariable UUID id, @RequestBody TransferReceiving.Mapping request) {
        return ResponseEntity.ok(ApiResponse.success("Mapping saved", HttpStatus.OK, receiving.map(id, request)));
    }

    @PostMapping("/org-transfers/{id}/accept")
    @PreAuthorize("@access.can('TRANSFER_ACCEPT')")
    @Operation(summary = "Accept (every item mapped; an immediate hand-over needs evidenceMediaIds and completes at once)")
    public ResponseEntity<ApiResponse<TransferReceiving.Preview>> accept(@PathVariable UUID id,
                                                                       @RequestBody TransferReceiving.Acceptance request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer accepted", HttpStatus.OK, receiving.accept(id, request)));
    }

    @PostMapping("/org-transfers/{id}/reject")
    @PreAuthorize("@access.can('TRANSFER_ACCEPT')")
    @Operation(summary = "Reject with a reason")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> reject(@PathVariable UUID id,
                                                                          @RequestBody TransferService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Transfer rejected", HttpStatus.OK, receiving.reject(id, request)));
    }

    @PostMapping("/org-transfers/{id}/request-changes")
    @PreAuthorize("@access.can('TRANSFER_ACCEPT')")
    @Operation(summary = "Ask the sender for changes, with a note")
    public ResponseEntity<ApiResponse<TransferService.TransferView>> requestChanges(@PathVariable UUID id,
                                                                                  @RequestBody TransferService.Decision request) {
        return ResponseEntity.ok(ApiResponse.success("Changes requested", HttpStatus.OK, receiving.requestChanges(id, request)));
    }
}
