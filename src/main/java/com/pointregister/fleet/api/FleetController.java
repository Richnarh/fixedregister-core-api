package com.pointregister.fleet.api;

import com.pointregister.factory.Pagination;
import com.pointregister.fleet.application.FleetService;
import com.pointregister.fleet.domain.FleetAccident;
import com.pointregister.fleet.domain.FleetDriver;
import com.pointregister.fleet.domain.FleetTrip;
import com.pointregister.records.PagedResult;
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
 * The Fleet and Transport pack: drivers and licences, the fuel log, the trip log, accident reports and tracker
 * positions. Each part answers 404 FEATURE_NOT_ENABLED to an organisation whose sectors do not include it.
 */
@RestController
@NullMarked
@Tag(name = "Fleet")
public class FleetController {
    private final FleetService fleet;

    public FleetController(FleetService fleet) {
        this.fleet = fleet;
    }

    // ---- drivers

    @GetMapping("/fleet/drivers")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "Drivers in reach (?branchId=&status=ACTIVE|INACTIVE&q=), each with its licence state: VALID, EXPIRING (30 days) or EXPIRED")
    public ResponseEntity<ApiResponse<List<FleetService.DriverView>>> drivers(@RequestParam(required = false) @Nullable UUID branchId,
                                                                             @RequestParam(required = false) FleetDriver.@Nullable Status status,
                                                                             @RequestParam(required = false) @Nullable String q) {
        return ResponseEntity.ok(ApiResponse.success("Drivers retrieved successfully", HttpStatus.OK, fleet.drivers(branchId, status, q)));
    }

    @GetMapping("/fleet/drivers/{id}")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "A driver")
    public ResponseEntity<ApiResponse<FleetService.DriverView>> driver(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Driver retrieved successfully", HttpStatus.OK, fleet.driver(id)));
    }

    @PostMapping("/fleet/drivers")
    @PreAuthorize("@access.can('FLEET_MANAGE')")
    @Operation(summary = "Add a driver {fullName, branchId, licenceNumber, licenceClasses [A..H], licenceExpiry, membershipId?, phone?, medicalExpiry?}")
    public ResponseEntity<ApiResponse<FleetService.DriverView>> createDriver(@RequestBody FleetService.DriverIn request) {
        return new ResponseEntity<>(ApiResponse.success("Driver added", HttpStatus.CREATED, fleet.createDriver(request)), HttpStatus.CREATED);
    }

    @PatchMapping("/fleet/drivers/{id}")
    @PreAuthorize("@access.can('FLEET_MANAGE')")
    @Operation(summary = "Change a driver {version, ...; clearMember, clearMedicalExpiry}; a renewed licence (new expiry) is reminded about again before it expires")
    public ResponseEntity<ApiResponse<FleetService.DriverView>> updateDriver(@PathVariable UUID id, @RequestBody FleetService.DriverIn request) {
        return ResponseEntity.ok(ApiResponse.success("Driver saved", HttpStatus.OK, fleet.updateDriver(id, request)));
    }

    // ---- fuel

    @GetMapping("/fleet/fuel")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "The fuel log, newest first (?assetId=&driverId=&from=&to=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<PagedResult<FleetService.FuelView>>> fuel(@RequestParam(required = false) @Nullable UUID assetId,
                                                                               @RequestParam(required = false) @Nullable UUID driverId,
                                                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                                                               @RequestParam(required = false) @Nullable UUID branchId,
                                                                               @RequestParam(required = false) @Nullable String sector,
                                                                               @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Fuel log retrieved successfully", HttpStatus.OK,
                fleet.fuel(assetId, driverId, from, to, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }

    @PostMapping("/fleet/fuel")
    @PreAuthorize("@access.can('FLEET_LOG')")
    @Operation(summary = "Log a fill {assetId, litres, amount, odometerKm?, fullTank (default true), driverId?, filledAt?, fuelType?, payment?, station?, receiptNumber?}; "
            + "the odometer is the vehicle's meter reading too")
    public ResponseEntity<ApiResponse<FleetService.FuelView>> logFuel(@RequestBody FleetService.FuelIn request) {
        return new ResponseEntity<>(ApiResponse.success("Fill logged", HttpStatus.CREATED, fleet.logFuel(request)), HttpStatus.CREATED);
    }

    // ---- trips

    @GetMapping("/fleet/trips")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "The trip log, newest first (?assetId=&driverId=&status=OPEN|CLOSED|CANCELLED&from=&to=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<PagedResult<FleetService.TripView>>> trips(@RequestParam(required = false) @Nullable UUID assetId,
                                                                                @RequestParam(required = false) @Nullable UUID driverId,
                                                                                @RequestParam(required = false) FleetTrip.@Nullable Status status,
                                                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                                                                @RequestParam(required = false) @Nullable UUID branchId,
                                                                                @RequestParam(required = false) @Nullable String sector,
                                                                                @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Trips retrieved successfully", HttpStatus.OK,
                fleet.trips(assetId, driverId, status, from, to, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }

    @GetMapping("/fleet/trips/{id}")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "A trip")
    public ResponseEntity<ApiResponse<FleetService.TripView>> trip(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Trip retrieved successfully", HttpStatus.OK, fleet.trip(id)));
    }

    @PostMapping("/fleet/trips")
    @PreAuthorize("@access.can('FLEET_LOG')")
    @Operation(summary = "Start a trip {assetId, purpose, driverId?, origin?, destination?, startOdometer?, startedAt?}: one open trip per vehicle and per driver; "
            + "a driver whose licence has expired may not start one")
    public ResponseEntity<ApiResponse<FleetService.TripView>> startTrip(@RequestBody FleetService.TripStart request) {
        return new ResponseEntity<>(ApiResponse.success("Trip started", HttpStatus.CREATED, fleet.startTrip(request)), HttpStatus.CREATED);
    }

    @PostMapping("/fleet/trips/{id}/end")
    @PreAuthorize("@access.can('FLEET_LOG')")
    @Operation(summary = "End a trip {version, endOdometer?, endedAt?, note?}: the distance follows from the two odometer readings")
    public ResponseEntity<ApiResponse<FleetService.TripView>> endTrip(@PathVariable UUID id, @RequestBody FleetService.TripEnd request) {
        return ResponseEntity.ok(ApiResponse.success("Trip ended", HttpStatus.OK, fleet.endTrip(id, request)));
    }

    @PostMapping("/fleet/trips/{id}/cancel")
    @PreAuthorize("@access.can('FLEET_LOG')")
    @Operation(summary = "Cancel an open trip that did not happen {version, note?}")
    public ResponseEntity<ApiResponse<FleetService.TripView>> cancelTrip(@PathVariable UUID id, @RequestBody FleetService.TripEnd request) {
        return ResponseEntity.ok(ApiResponse.success("Trip cancelled", HttpStatus.OK, fleet.cancelTrip(id, request)));
    }

    // ---- accidents

    @GetMapping("/fleet/accidents")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "Accident reports, newest first (?assetId=&driverId=&status=OPEN|CLOSED&from=&to=&branchId=&sector=); severity and "
            + "costEstimate come from the linked damage report")
    public ResponseEntity<ApiResponse<PagedResult<FleetService.AccidentView>>> accidents(@RequestParam(required = false) @Nullable UUID assetId,
                                                                                        @RequestParam(required = false) @Nullable UUID driverId,
                                                                                        @RequestParam(required = false) FleetAccident.@Nullable Status status,
                                                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                                                                        @RequestParam(required = false) @Nullable UUID branchId,
                                                                                        @RequestParam(required = false) @Nullable String sector,
                                                                                        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Accidents retrieved successfully", HttpStatus.OK,
                fleet.accidents(assetId, driverId, status, from, to, branchId, sector, Pagination.pageRequest(page, size, 200))));
    }

    @GetMapping("/fleet/accidents/{id}")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "An accident report")
    public ResponseEntity<ApiResponse<FleetService.AccidentView>> accident(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Accident retrieved successfully", HttpStatus.OK, fleet.accident(id)));
    }

    @PostMapping("/fleet/accidents")
    @PreAuthorize("@access.can('FLEET_LOG')")
    @Operation(summary = "Report an accident {assetId, location, description, severity, driverId?, occurredAt?, costEstimate?, injuries?, policeStation?, "
            + "policeReportNumber?, thirdParty...?, outOfService?, mediaIds?}: also a damage report on the vehicle; fleet managers are told")
    public ResponseEntity<ApiResponse<FleetService.AccidentView>> reportAccident(@RequestBody FleetService.AccidentIn request) {
        return new ResponseEntity<>(ApiResponse.success("Accident reported", HttpStatus.CREATED, fleet.reportAccident(request)), HttpStatus.CREATED);
    }

    @PatchMapping("/fleet/accidents/{id}")
    @PreAuthorize("@access.can('FLEET_MANAGE')")
    @Operation(summary = "Update an accident {version, claimStatus NONE|FILED|APPROVED|SETTLED|REJECTED, claimNumber, claimAmount, clearClaimAmount, policeReportNumber, status OPEN|CLOSED}")
    public ResponseEntity<ApiResponse<FleetService.AccidentView>> updateAccident(@PathVariable UUID id, @RequestBody FleetService.AccidentChange request) {
        return ResponseEntity.ok(ApiResponse.success("Accident saved", HttpStatus.OK, fleet.updateAccident(id, request)));
    }

    // ---- trackers and the summary

    @PostMapping("/fleet/tracker-positions")
    @PreAuthorize("@access.can('FLEET_MANAGE')")
    @Operation(summary = "Positions from the tracker provider [{trackerId, lat, lng, accuracyM?}] (at most 500): each placed on the map for the vehicle "
            + "with that tracker ID; unknown trackers are listed back")
    public ResponseEntity<ApiResponse<FleetService.TrackerResult>> trackerPositions(@RequestBody List<FleetService.TrackerPosition> request) {
        return ResponseEntity.ok(ApiResponse.success("Positions recorded", HttpStatus.OK, fleet.trackerPositions(request)));
    }

    @GetMapping("/fleet/summary")
    @PreAuthorize("@access.can('FLEET_VIEW')")
    @Operation(summary = "Fuel, distance, trips and accidents per vehicle over a period (?from=&to=&branchId=&sector=, a month back by default), "
            + "and the licences expiring or expired")
    public ResponseEntity<ApiResponse<FleetService.Summary>> summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                                                                     @RequestParam(required = false) @Nullable UUID branchId,
                                                                     @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Fleet summary retrieved successfully", HttpStatus.OK, fleet.summary(from, to, branchId, sector)));
    }
}
