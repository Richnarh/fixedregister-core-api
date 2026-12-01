package com.pointregister.notification.api;

import com.pointregister.factory.Pagination;
import com.pointregister.notification.application.NotificationCentre;
import com.pointregister.notification.domain.Delivery;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

/** The bell and notification centre, each member's choices, the organisation's settings and delivery log, and providers' reports. */
@RestController
@NullMarked
@Tag(name = "Notifications")
public class NotificationController {
    private static final int MAX_PAGE_SIZE = 100;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NotificationCentre centre;

    public NotificationController(NotificationCentre centre) {
        this.centre = centre;
    }

    // ---- the bell (every signed-in member)

    @GetMapping("/notifications")
    @Operation(summary = "The signed-in member's notifications, newest first (?unread=true&page=&size=)")
    public ResponseEntity<ApiResponse<PagedResult<NotificationCentre.NotificationView>>> list(@RequestParam(required = false) @Nullable Boolean unread,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Notifications retrieved successfully", HttpStatus.OK,
                centre.list(unread, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @GetMapping("/notifications/unread-count")
    @Operation(summary = "The bell's badge")
    public ResponseEntity<ApiResponse<Map<String, Long>>> unread() {
        return ResponseEntity.ok(ApiResponse.success("Unread count", HttpStatus.OK, Map.of("unread", centre.unreadCount())));
    }

    @PostMapping("/notifications/{id}/read")
    @Operation(summary = "Mark one notification read; answers the unread count")
    public ResponseEntity<ApiResponse<Map<String, Long>>> read(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Marked read", HttpStatus.OK, Map.of("unread", centre.read(id))));
    }

    @PostMapping("/notifications/read-all")
    @Operation(summary = "Mark every notification read")
    public ResponseEntity<ApiResponse<Map<String, Long>>> readAll() {
        return ResponseEntity.ok(ApiResponse.success("All marked read", HttpStatus.OK, Map.of("unread", centre.readAll())));
    }

    // ---- the member's choices

    @GetMapping("/me/notification-preferences")
    @Operation(summary = "Channels per type (mandatory ones locked), digest, quiet hours, text message opt-in")
    public ResponseEntity<ApiResponse<NotificationCentre.Preferences>> preferences() {
        return ResponseEntity.ok(ApiResponse.success("Preferences retrieved successfully", HttpStatus.OK, centre.preferences()));
    }

    @PutMapping("/me/notification-preferences")
    @Operation(summary = "Change channels per type, the digest and quiet hours")
    public ResponseEntity<ApiResponse<NotificationCentre.Preferences>> setPreferences(@RequestBody NotificationCentre.PreferencesChange request) {
        return ResponseEntity.ok(ApiResponse.success("Preferences saved", HttpStatus.OK, centre.setPreferences(request)));
    }

    @PostMapping("/me/sms-consent")
    @Operation(summary = "Opt in to text messages at your verified phone number")
    public ResponseEntity<ApiResponse<NotificationCentre.Preferences>> optIn() {
        return ResponseEntity.ok(ApiResponse.success("Text messages on", HttpStatus.OK, centre.optIn()));
    }

    @DeleteMapping("/me/sms-consent")
    @Operation(summary = "Opt out of text messages")
    public ResponseEntity<ApiResponse<NotificationCentre.Preferences>> optOut() {
        return ResponseEntity.ok(ApiResponse.success("Text messages off", HttpStatus.OK, centre.optOut()));
    }

    // ---- the organisation

    @GetMapping("/organisation/notification-settings")
    @PreAuthorize("@access.can('NOTIFICATION_SETTINGS')")
    @Operation(summary = "Sender name, reply-to, sign-off, quiet hours and this month's text message use")
    public ResponseEntity<ApiResponse<NotificationCentre.SettingsView>> settings() {
        return ResponseEntity.ok(ApiResponse.success("Settings retrieved successfully", HttpStatus.OK, centre.settings()));
    }

    @PutMapping("/organisation/notification-settings")
    @PreAuthorize("@access.can('NOTIFICATION_SETTINGS')")
    @Operation(summary = "Change the sender name, reply-to, sign-off and quiet hours")
    public ResponseEntity<ApiResponse<NotificationCentre.SettingsView>> setSettings(@RequestBody NotificationCentre.SettingsChange request) {
        return ResponseEntity.ok(ApiResponse.success("Settings saved", HttpStatus.OK, centre.setSettings(request)));
    }

    @GetMapping("/organisation/deliveries")
    @PreAuthorize("@access.can('NOTIFICATION_SETTINGS')")
    @Operation(summary = "The delivery log (?status=&channel=&page=&size=): sent, delivered and failed, with reasons and cost")
    public ResponseEntity<ApiResponse<PagedResult<NotificationCentre.DeliveryView>>> deliveries(
            @RequestParam(required = false) Delivery.@Nullable Status status, @RequestParam(required = false) Delivery.@Nullable Channel channel,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success("Deliveries retrieved successfully", HttpStatus.OK,
                centre.deliveries(status, channel, Pagination.pageRequest(page, size, MAX_PAGE_SIZE))));
    }

    @PostMapping("/organisation/deliveries/{id}/resend")
    @PreAuthorize("@access.can('NOTIFICATION_SETTINGS')")
    @Operation(summary = "Send a failed delivery again")
    public ResponseEntity<ApiResponse<NotificationCentre.DeliveryView>> resend(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success("Queued again", HttpStatus.OK, centre.resend(id)));
    }

    // ---- providers' delivery reports (no sign-in; the signature is the permission)

    @PostMapping("/webhooks/{channel}/{provider}")
    @Operation(summary = "A provider's delivery report {providerId, status: DELIVERED|FAILED, error, cost}, signed with X-Signature (HMAC-SHA256)")
    public ResponseEntity<ApiResponse<Void>> report(@PathVariable String channel, @PathVariable String provider, @RequestBody byte[] body,
                                                    @RequestHeader(value = "X-Signature", required = false) @Nullable String signature) {
        String ch = "sms".equalsIgnoreCase(channel) ? "sms" : "email".equalsIgnoreCase(channel) ? "email" : null;
        if (ch == null) return ResponseEntity.notFound().build();
        NotificationCentre.Report in;
        try {
            in = JSON.readValue(body, NotificationCentre.Report.class);
        } catch (RuntimeException e) {
            in = null;
        }
        centre.report(ch, provider, body, signature, in);
        return ResponseEntity.ok(ApiResponse.success("Recorded", HttpStatus.OK, null));
    }
}
