package com.pointregister.location.domain;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The checks on a location that need no database: placement in the tree, digital address and GPS. */
public final class LocationRules {
    /** A Ghana Post GPS address: region letters, area digits, unique digits; dashes and spaces optional. */
    private static final Pattern DIGITAL_ADDRESS = Pattern.compile("([A-Z]{2})[-\\s]*([0-9]{3,4})[-\\s]*([0-9]{4})");

    private LocationRules() {
    }

    /**
     * The address as stored, {@code GA-183-8164}, from what people type ({@code ga 183 8164}, {@code GA1838164});
     * null for blank. 400 {@code DIGITAL_ADDRESS_INVALID} for anything else.
     */
    public static String normaliseDigitalAddress(String input) {
        if (input == null || input.isBlank()) return null;
        String value = input.trim().toUpperCase(Locale.ROOT);
        Matcher m = DIGITAL_ADDRESS.matcher(value);
        // without separators the last four digits are the unique part: 7 digits split 3 + 4, 8 split 4 + 4
        if (m.matches()) return m.group(1) + "-" + m.group(2) + "-" + m.group(3);
        throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the digital address as on GhanaPost GPS, e.g. GA-183-8164.",
                "DIGITAL_ADDRESS_INVALID");
    }

    /** Latitude and longitude come together and within range; 400 {@code GPS_INVALID} otherwise. */
    public static void checkGps(BigDecimal lat, BigDecimal lng) {
        if (lat == null && lng == null) return;
        if (lat == null || lng == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter both the latitude and the longitude.", "GPS_INVALID");
        }
        if (lat.abs().compareTo(BigDecimal.valueOf(90)) > 0 || lng.abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The GPS position is out of range.", "GPS_INVALID");
        }
    }

    /**
     * A location of {@code type} may sit under {@code parent} (null: at the top of the branch) and hold
     * {@code childTypes}; 400 {@code LOCATION_TYPE_ORDER} otherwise, e.g. a building inside a floor.
     */
    public static void checkPlacement(Location.Type parent, Location.Type type, Collection<Location.Type> childTypes) {
        if (parent != null && !parent.mayHold(type)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A " + word(parent) + " cannot hold a " + word(type)
                    + ". The order is site, building, floor, room.", "LOCATION_TYPE_ORDER");
        }
        for (Location.Type child : childTypes) {
            if (!type.mayHold(child)) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A " + word(type) + " cannot hold a " + word(child)
                        + ", and this location does. The order is site, building, floor, room.", "LOCATION_TYPE_ORDER");
            }
        }
    }

    /** Whether {@code path} equals {@code root} or lies below it (ltree {@code path <@ root}). */
    public static boolean isInSubtree(String path, String root) {
        return path.equals(root) || path.startsWith(root + ".");
    }

    static String word(Location.Type type) {
        return type.name().toLowerCase(Locale.ROOT);
    }
}
