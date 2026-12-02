package com.pointregister.fleet.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** The Fleet pack's rules: licences, odometers, consumption between full fills. No Spring, no database. */
public final class FleetRules {
    /** The DVLA licence classes. */
    public static final Set<String> LICENCE_CLASSES = Set.of("A", "B", "C", "D", "E", "F", "G", "H");
    /** A licence is reminded about this many days before it expires. */
    public static final int LICENCE_WARNING_DAYS = 30;

    public enum LicenceState { VALID, EXPIRING, EXPIRED }

    private FleetRules() {
    }

    /** The classes in capitals, each once; 400 {@code LICENCE_CLASS_INVALID} for one the DVLA does not issue. */
    public static List<String> classes(List<String> in) {
        if (in == null) return List.of();
        TreeSet<String> out = new TreeSet<>();
        for (String c : in) {
            if (c == null || c.isBlank()) continue;
            String k = c.trim().toUpperCase(Locale.ROOT);
            if (!LICENCE_CLASSES.contains(k)) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Licence classes are A to H.", "LICENCE_CLASS_INVALID");
            }
            out.add(k);
        }
        return List.copyOf(out);
    }

    public static LicenceState licence(LocalDate expiry, LocalDate today) {
        if (expiry.isBefore(today)) return LicenceState.EXPIRED;
        return ChronoUnit.DAYS.between(today, expiry) <= LICENCE_WARNING_DAYS ? LicenceState.EXPIRING : LicenceState.VALID;
    }

    /** Text trimmed, null when blank; 400 {@code code} when longer than {@code max}. */
    static String text(String s, int max, String code) {
        if (s == null || s.isBlank()) return null;
        String t = s.strip();
        if (t.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return t;
    }

    static String required(String s, int max, String code, String message) {
        String t = text(s, max, code);
        if (t == null) throw new ApiError(HttpStatus.BAD_REQUEST, message, code);
        return t;
    }

    /** A positive amount (2 decimals); 400 {@code code} otherwise. */
    static BigDecimal positive(BigDecimal v, String code, String message) {
        if (v == null || v.signum() <= 0) throw new ApiError(HttpStatus.BAD_REQUEST, message, code);
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal notNegative(BigDecimal v, String code) {
        if (v == null) return null;
        if (v.signum() < 0) throw new ApiError(HttpStatus.BAD_REQUEST, "Not below zero.", code);
        return v;
    }

    /**
     * The odometer may not go back from the vehicle's last reading: 409 {@code ODOMETER_BACKWARDS} (a new meter is a
     * reset, entered on the asset's meter readings).
     */
    static void requireForward(BigDecimal reading, BigDecimal last) {
        if (reading != null && last != null && reading.compareTo(last) < 0) {
            throw new ApiError(HttpStatus.CONFLICT, "The odometer reads less than the last reading (" + last.stripTrailingZeros().toPlainString()
                    + " km). Check the figure, or record a new meter on the vehicle first.", "ODOMETER_BACKWARDS");
        }
    }

    /** A fill as consumption needs it. */
    public record Fill(BigDecimal odometerKm, BigDecimal litres, boolean fullTank) {
    }

    /** Kilometres a litre over the fills in order: from the first full fill with an odometer to the last; null when it cannot be told. */
    public static BigDecimal kmPerLitre(List<Fill> fills) {
        Fill start = null;
        BigDecimal litres = BigDecimal.ZERO;
        BigDecimal distance = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        for (Fill f : fills) {
            if (start == null) {
                if (f.fullTank() && f.odometerKm() != null) start = f;
                continue;
            }
            pending = pending.add(f.litres());
            if (f.fullTank() && f.odometerKm() != null && f.odometerKm().compareTo(start.odometerKm()) > 0) {
                distance = distance.add(f.odometerKm().subtract(start.odometerKm()));
                litres = litres.add(pending);
                pending = BigDecimal.ZERO;
                start = f;
            }
        }
        if (litres.signum() <= 0 || distance.signum() <= 0) return null;
        return distance.divide(litres, 2, RoundingMode.HALF_UP);
    }

    /** The trip's distance, from its two odometer readings; null when one is missing. */
    static BigDecimal distance(BigDecimal start, BigDecimal end) {
        if (start == null || end == null) return null;
        return end.subtract(start).max(BigDecimal.ZERO);
    }

    /** ACC-2026-00001. */
    static String accidentNumber(int year, long n) {
        return String.format("ACC-%d-%05d", year, n);
    }
}
