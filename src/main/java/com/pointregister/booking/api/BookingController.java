package com.pointregister.booking.api;

import com.pointregister.booking.application.BookingService;
import com.pointregister.booking.domain.Booking;
import com.pointregister.factory.Pagination;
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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** The booking and rental calendar. */
@RestController
@NullMarked
@Tag(name = "Bookings")
public class BookingController {
    private static final int MAX_PAGE_SIZE = 100;

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/bookings")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Bookings in reach, by start (?status=&assetId=&from=&to=&branchId=&sector=&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<BookingService.BookingView>>> list(
            @RequestParam(required = false) Booking.@Nullable Status status, @RequestParam(required = false) @Nullable UUID assetId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Nullable OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Nullable OffsetDateTime to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Bookings retrieved successfully", HttpStatus.OK,
                bookings.list(Pagination.pageRequest(page, size, MAX_PAGE_SIZE), status, assetId, from, to, branchId, sector)));
    }

    @GetMapping("/bookings/calendar")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Every booked asset overlapping the period (?from=&to=&assetId=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<List<BookingService.CalendarEntry>>> calendar(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Nullable UUID assetId, @RequestParam(required = false) @Nullable UUID branchId,
            @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Calendar retrieved successfully", HttpStatus.OK,
                bookings.calendar(from, to, assetId, branchId, sector)));
    }

    @GetMapping("/bookings/availability")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Whether each asset is free in the window, or the bookings in the way (?assetIds=&from=&to=&excludeBookingId=)")
    public ResponseEntity<ApiResponse<List<BookingService.Availability>>> availability(@RequestParam List<UUID> assetIds,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Nullable UUID excludeBookingId) {
        return ResponseEntity.ok(ApiResponse.success("Availability retrieved successfully", HttpStatus.OK,
                bookings.availability(assetIds, from, to, excludeBookingId)));
    }

    @GetMapping("/bookings/utilisation")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "Each booked asset's bookings, hours, share of the period and rental (?from=&to=&branchId=&sector=)")
    public ResponseEntity<ApiResponse<List<BookingService.Utilisation>>> utilisation(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Nullable UUID branchId, @RequestParam(required = false) @Nullable String sector) {
        return ResponseEntity.ok(ApiResponse.success("Utilisation retrieved successfully", HttpStatus.OK, bookings.utilisation(from, to, branchId, sector)));
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize("@access.can('ASSET_VIEW')")
    @Operation(summary = "One booking: its assets, amounts, damage and inspections")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Booking retrieved successfully", HttpStatus.OK, bookings.get(id)));
    }

    @PostMapping("/bookings")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "A booking {thirdPartyId? | customerName (+ customerPhone) | memberId, startsAt, endsAt, items: [{assetId, ratePerDay?}], "
            + "branchId?, purpose?, deposit?, currency?, note?, confirm?}")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> create(@RequestBody BookingService.NewBooking request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Booking created", HttpStatus.CREATED, bookings.create(request)));
    }

    @PatchMapping("/bookings/{id}")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "Change a booking before check-out {version, ...}")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> update(@PathVariable UUID id, @RequestBody BookingService.BookingChange request) {
        return ResponseEntity.ok(ApiResponse.success("Booking updated", HttpStatus.OK, bookings.update(id, request)));
    }

    @PostMapping("/bookings/{id}/confirm")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "Confirm {version}: refused when another confirmed booking has an asset in that time")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> confirm(@PathVariable UUID id, @RequestBody BookingService.Version request) {
        return ResponseEntity.ok(ApiResponse.success("Booking confirmed", HttpStatus.OK, bookings.confirm(id, request)));
    }

    @PostMapping("/bookings/{id}/check-out")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "Hand the assets over {version, inspectionTemplateId?}")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> checkOut(@PathVariable UUID id, @RequestBody BookingService.CheckOut request) {
        return ResponseEntity.ok(ApiResponse.success("Booking checked out", HttpStatus.OK, bookings.checkOut(id, request)));
    }

    @PostMapping("/bookings/{id}/return")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "Take assets back {version, items?: [{assetId, damageCharge?, damageNote?}], inspectionTemplateId?, note?}")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> giveBack(@PathVariable UUID id, @RequestBody BookingService.Return request) {
        return ResponseEntity.ok(ApiResponse.success("Assets returned", HttpStatus.OK, bookings.giveBack(id, request)));
    }

    @PostMapping("/bookings/{id}/cancel")
    @PreAuthorize("@access.can('BOOKING_MANAGE')")
    @Operation(summary = "Cancel before check-out {note?}")
    public ResponseEntity<ApiResponse<BookingService.BookingView>> cancel(@PathVariable UUID id,
                                                                         @RequestBody(required = false) BookingService.@Nullable Cancel request) {
        return ResponseEntity.ok(ApiResponse.success("Booking cancelled", HttpStatus.OK, bookings.cancel(id, request)));
    }
}
