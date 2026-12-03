package com.pointregister.banking.api;

import com.pointregister.banking.application.BankingRules;
import com.pointregister.banking.application.BankingService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.Pagination;
import com.pointregister.records.PagedResult;
import com.pointregister.report.application.ReportWriter;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * The Banking and Finance pack: the IT inventory (IT_ASSETS), software licences and their seats (LICENCES), the Bank of
 * Ghana CISD inventory report (CISD_REPORT) and data wipes with their certificates (DATA_WIPE). Each answers 404
 * FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Banking")
public class BankingController {
    private final BankingService banking;

    public BankingController(BankingService banking) {
        this.banking = banking;
    }

    @GetMapping("/banking/it-assets")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The IT inventory (?branchId=&sector=&flag=UNENCRYPTED_DATA|NO_CLASSIFICATION|SUPPORT_EXPIRED|NO_CUSTODIAN|NO_HOSTNAME|"
            + "DUPLICATE_IP|DUPLICATE_HOSTNAME&q=&page=&size=): each device's IT fields and flags, and how many devices have each flag")
    public ResponseEntity<ApiResponse<BankingService.ItInventory>> itAssets(@RequestParam(required = false) @Nullable UUID branchId,
                                                                           @RequestParam(required = false) @Nullable String sector,
                                                                           @RequestParam(required = false) BankingRules.@Nullable Flag flag,
                                                                           @RequestParam(required = false) @Nullable String q,
                                                                           @RequestParam(defaultValue = "0") int page,
                                                                           @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("IT assets retrieved successfully", HttpStatus.OK,
                banking.itAssets(branchId, sector, flag, q, Pagination.pageRequest(page, size, 200))));
    }

    @GetMapping("/banking/licences")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Software licences (?branchId=&sector=&state=VALID|EXPIRING|EXPIRED|NO_EXPIRY): seats, in use, free, expiry (EXPIRING: 60 days)")
    public ResponseEntity<ApiResponse<List<BankingService.LicenceLine>>> licences(@RequestParam(required = false) @Nullable UUID branchId,
                                                                                 @RequestParam(required = false) @Nullable String sector,
                                                                                 @RequestParam(required = false) BankingRules.@Nullable LicenceState state) {
        return ResponseEntity.ok(ApiResponse.success("Licences retrieved successfully", HttpStatus.OK, banking.licences(branchId, sector, state)));
    }

    @GetMapping("/banking/licences/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "A licence and who holds its seats")
    public ResponseEntity<ApiResponse<BankingService.LicenceDetail>> licence(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Licence retrieved successfully", HttpStatus.OK, banking.licence(id)));
    }

    @PostMapping("/banking/licences/{id}/seats")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Give a seat {assetId (a device) or membershipId (a person), note?}")
    public ResponseEntity<ApiResponse<BankingService.LicenceDetail>> assignSeat(@PathVariable UUID id, @RequestBody BankingService.SeatIn request) {
        return new ResponseEntity<>(ApiResponse.success("Seat given", HttpStatus.CREATED, banking.assignSeat(id, request)), HttpStatus.CREATED);
    }

    @DeleteMapping("/banking/licences/{id}/seats/{seatId}")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Free a seat (?version=)")
    public ResponseEntity<ApiResponse<BankingService.LicenceDetail>> releaseSeat(@PathVariable UUID id, @PathVariable UUID seatId,
                                                                                @RequestParam(required = false) @Nullable Long version) {
        return ResponseEntity.ok(ApiResponse.success("Seat freed", HttpStatus.OK, banking.releaseSeat(id, seatId, version)));
    }

    @GetMapping("/banking/data-wipes")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Data wipes, newest first (?assetId=&branchId=&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<BankingService.WipeView>>> wipes(@RequestParam(required = false) @Nullable UUID assetId,
                                                                                  @RequestParam(required = false) @Nullable UUID branchId,
                                                                                  @RequestParam(required = false) @Nullable String sector,
                                                                                  @RequestParam(defaultValue = "0") int page,
                                                                                  @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Data wipes retrieved successfully", HttpStatus.OK,
                banking.wipes(assetId, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }

    @GetMapping("/banking/data-wipes/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "A data wipe (evidence: GET /media/{id}/download-url)")
    public ResponseEntity<ApiResponse<BankingService.WipeView>> wipe(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Data wipe retrieved successfully", HttpStatus.OK, banking.wipe(id)));
    }

    @PostMapping("/banking/data-wipes")
    @PreAuthorize("@access.can('ASSET_EDIT')")
    @Operation(summary = "Record a device's data wipe {assetId, method CLEAR|PURGE|DESTROY, performedBy, wipedOn?, standard? (NIST SP 800-88), "
            + "tool?, mediaSerial?, witnessedBy?, verified?, notes?, mediaIds? (evidence uploaded first)}: numbered WIPE-yyyy-nnnnn; a device "
            + "holding customer or internal data may then leave")
    public ResponseEntity<ApiResponse<BankingService.WipeView>> recordWipe(@RequestBody BankingService.WipeIn request) {
        return new ResponseEntity<>(ApiResponse.success("Data wipe recorded", HttpStatus.CREATED, banking.recordWipe(request)), HttpStatus.CREATED);
    }

    @GetMapping(value = "/banking/data-wipes/{id}/certificate", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "The data-wipe certificate (PDF; ?disposition=inline)")
    public ResponseEntity<byte[]> certificate(@PathVariable UUID id, @RequestParam(required = false) @Nullable String disposition) {
        return file(banking.certificate(id), disposition);
    }

    @GetMapping("/banking/cisd-report")
    @PreAuthorize("@access.can('REPORT_VIEW')")
    @Operation(summary = "The Bank of Ghana CISD inventory of information assets (?format=pdf|xlsx&branchId=&sector=&disposition=inline): devices, "
            + "licences, data wipes of 12 months, and the totals")
    public ResponseEntity<byte[]> cisdReport(@RequestParam(required = false) @Nullable String format, @RequestParam(required = false) @Nullable UUID branchId,
                                             @RequestParam(required = false) @Nullable String sector,
                                             @RequestParam(required = false) @Nullable String disposition) {
        ReportWriter.Format f = ReportWriter.Format.of(format);
        if (f == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose pdf or xlsx.", "FORMAT_INVALID");
        return file(banking.cisdReport(branchId, sector, f), disposition);
    }

    private static ResponseEntity<byte[]> file(BankingService.Document d, @Nullable String disposition) {
        ContentDisposition cd = ("inline".equalsIgnoreCase(disposition) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(d.fileName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, cd.toString()).contentType(MediaType.parseMediaType(d.contentType()))
                .body(d.bytes());
    }
}
