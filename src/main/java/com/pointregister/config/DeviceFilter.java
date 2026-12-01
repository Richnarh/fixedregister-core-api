package com.pointregister.config;

import com.pointregister.sync.application.AppVersionPolicy;
import com.pointregister.sync.application.DeviceService;
import com.pointregister.sync.application.SyncRules;
import com.pointregister.utils.ApiResponse;
import com.pointregister.utils.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * The mobile app's headers, on every request that carries them (after the security filters):
 * <ul>
 *   <li>{@code X-App-Version} below the oldest supported version ({@link AppVersionPolicy}: the platform console's, else
 *   {@code pointregister.mobile.min-app-version}): 426
 *   {@code UPGRADE_REQUIRED}, before anything else, sign-in included; not a version: 400 {@code APP_VERSION_INVALID}.</li>
 *   <li>{@code X-Device-Id} of a signed-in request: the device must be one of the member's and not revoked (401
 *   {@code DEVICE_REVOKED}, {@code DEVICE_UNKNOWN}).</li>
 *   <li>Any signed-in request whose session ({@code sid}) belonged to a revoked device: 401 {@code DEVICE_REVOKED}.</li>
 * </ul>
 */
public class DeviceFilter extends OncePerRequestFilter {
    public static final String DEVICE_HEADER = "X-Device-Id";
    public static final String VERSION_HEADER = "X-App-Version";

    private final DeviceService devices;
    private final AppVersionPolicy versions;
    private final JsonMapper json = JsonMapper.builder().build();

    public DeviceFilter(DeviceService devices, AppVersionPolicy versions) {
        this.devices = devices;
        this.versions = versions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String version = request.getHeader(VERSION_HEADER);
        if (version != null) {
            if (!SyncRules.validVersion(version)) {
                write(response, HttpStatus.BAD_REQUEST, "X-App-Version is not an app version (e.g. 1.4.2).", "APP_VERSION_INVALID", null);
                return;
            }
            String minimumVersion = versions.minimum();
            if (SyncRules.belowMinimum(version, minimumVersion)) {
                write(response, HttpStatus.UPGRADE_REQUIRED, "This version of the app is no longer supported. Update it to continue.",
                        "UPGRADE_REQUIRED", Map.of("minimumVersion", minimumVersion));
                return;
            }
        }
        // the session of a revoked device ends at once, even on requests that do not name the device
        RequestContext ctx = RequestContext.find().orElse(null);
        if (ctx != null && ctx.sessionId() != null && devices.sessionRevoked(ctx.sessionId())) {
            write(response, HttpStatus.UNAUTHORIZED, DeviceService.deviceDenied(DeviceService.DEVICE_REVOKED).getMessage(),
                    DeviceService.DEVICE_REVOKED, null);
            return;
        }
        String device = request.getHeader(DEVICE_HEADER);
        // registering is how a device gets an id: a phone whose old registration was revoked registers again
        boolean registering = "POST".equalsIgnoreCase(request.getMethod())
                && "/devices".equals(request.getRequestURI().substring(request.getContextPath().length()));
        if (device != null && !device.isBlank() && !registering && RequestContext.find().isPresent()) {
            UUID id;
            try {
                id = UUID.fromString(device.trim());
            } catch (IllegalArgumentException e) {
                write(response, HttpStatus.BAD_REQUEST, DEVICE_HEADER + " is not a device id.", "DEVICE_ID_INVALID", null);
                return;
            }
            String denial = devices.denialFor(id);
            if (denial != null) {
                write(response, HttpStatus.UNAUTHORIZED, DeviceService.deviceDenied(denial).getMessage(), denial, null);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private void write(HttpServletResponse response, HttpStatus status, String message, String code, Object data) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(json.writeValueAsString(ApiResponse.error(message, status, data, code)));
    }
}
