package com.pointregister.maintenance.api;

import com.pointregister.maintenance.application.ServiceContractService;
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

/** Vendors' service contracts: cover, dates, targets, documents and how the vendor did. */
@RestController
@NullMarked
@Tag(name = "Maintenance: contracts")
public class ServiceContractController {
    private final ServiceContractService contracts;

    public ServiceContractController(ServiceContractService contracts) {
        this.contracts = contracts;
    }

    @GetMapping("/service-contracts")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "Contracts by end date (?vendorId=&active=&expiringWithin=days&assetId= those covering the asset today), with performance")
    public ResponseEntity<ApiResponse<List<ServiceContractService.ContractView>>> list(@RequestParam(required = false) @Nullable UUID vendorId,
            @RequestParam(required = false) @Nullable Boolean active, @RequestParam(required = false) @Nullable Integer expiringWithin,
            @RequestParam(required = false) @Nullable UUID assetId) {
        return ResponseEntity.ok(ApiResponse.success("Contracts retrieved successfully", HttpStatus.OK,
                contracts.list(vendorId, active, expiringWithin, assetId)));
    }

    @PostMapping("/service-contracts")
    @PreAuthorize("@access.can('VENDOR_CONTRACT_MANAGE')")
    @Operation(summary = "A contract: vendor, number, scope {assetIds, categoryIds, branchIds}, dates, value, terms, visits, targets by priority, parts included")
    public ResponseEntity<ApiResponse<ServiceContractService.ContractView>> create(@RequestBody ServiceContractService.ContractIn request) {
        return new ResponseEntity<>(ApiResponse.success("Contract created", HttpStatus.CREATED, contracts.create(request)), HttpStatus.CREATED);
    }

    @GetMapping("/service-contracts/{id}")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "A contract, with its performance")
    public ResponseEntity<ApiResponse<ServiceContractService.ContractView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Contract retrieved successfully", HttpStatus.OK, contracts.get(id)));
    }

    @PatchMapping("/service-contracts/{id}")
    @PreAuthorize("@access.can('VENDOR_CONTRACT_MANAGE')")
    @Operation(summary = "Change a contract (only the values sent); a new end date renews its expiry reminders")
    public ResponseEntity<ApiResponse<ServiceContractService.ContractView>> update(@PathVariable UUID id,
                                                                                @RequestBody ServiceContractService.ContractIn request) {
        return ResponseEntity.ok(ApiResponse.success("Contract saved", HttpStatus.OK, contracts.update(id, request)));
    }

    @GetMapping("/service-contracts/{id}/documents")
    @PreAuthorize("@access.can('MAINTENANCE_VIEW')")
    @Operation(summary = "The contract's documents")
    public ResponseEntity<ApiResponse<List<MediaService.MediaView>>> documents(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Documents retrieved successfully", HttpStatus.OK, contracts.documents(id)));
    }

    public record Documents(@Nullable List<UUID> mediaIds) {
    }

    @PostMapping("/service-contracts/{id}/documents")
    @PreAuthorize("@access.can('VENDOR_CONTRACT_MANAGE')")
    @Operation(summary = "Attach the caller's uploaded files to the contract (kept as evidence)")
    public ResponseEntity<ApiResponse<List<MediaService.MediaView>>> attach(@PathVariable UUID id, @RequestBody Documents request) {
        return ResponseEntity.ok(ApiResponse.success("Documents attached", HttpStatus.OK, contracts.attach(id, request.mediaIds())));
    }
}
