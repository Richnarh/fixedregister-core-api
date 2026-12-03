package com.pointregister.banking.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/** The Banking pack's rules: the IT inventory's flags, licence seats and expiry, wipe certificate numbers. No Spring, no database. */
public final class BankingRules {
    /** A licence expiring within this many days is EXPIRING. */
    public static final int LICENCE_WARNING_DAYS = 60;
    /** The data a device may hold that must be wiped before it leaves. */
    public static final Set<String> SENSITIVE = Set.of("Customer data", "Internal");
    /** The kinds of device whose disk can be encrypted (the template's Disk encrypted field). */
    public static final Set<String> ENCRYPTABLE = Set.of("DESKTOPS_LAPTOPS", "SERVERS_STORAGE", "MOBILE_DEVICES");
    /** The kinds of device given to a person. */
    public static final Set<String> PERSONAL = Set.of("DESKTOPS_LAPTOPS", "MOBILE_DEVICES");

    public enum Flag {
        /** Holds customer or internal data and its disk is not encrypted. */
        UNENCRYPTED_DATA,
        /** Its data held is not recorded. */
        NO_CLASSIFICATION,
        /** Its support contract has ended. */
        SUPPORT_EXPIRED,
        /** A laptop, desktop or phone in use with no one holding it. */
        NO_CUSTODIAN,
        /** No hostname (computers and servers). */
        NO_HOSTNAME,
        /** Another device has the same IP address. */
        DUPLICATE_IP,
        /** Another device has the same hostname. */
        DUPLICATE_HOSTNAME
    }

    public enum LicenceState { VALID, EXPIRING, EXPIRED, NO_EXPIRY }

    /** One IT device as the inventory reads it. */
    public record Device(String kind, String status, boolean custodian, String hostname, String ip, String classification, String encryption,
                         LocalDate supportExpiry) {
    }

    private BankingRules() {
    }

    /** A device's flags; {@code duplicateIp}/{@code duplicateHostname}: another device shares them. */
    public static List<Flag> flags(Device d, LocalDate today, boolean duplicateIp, boolean duplicateHostname) {
        List<Flag> out = new ArrayList<>();
        boolean sensitive = d.classification() != null && SENSITIVE.contains(d.classification());
        if (sensitive && ENCRYPTABLE.contains(d.kind()) && !"true".equalsIgnoreCase(d.encryption())) out.add(Flag.UNENCRYPTED_DATA);
        if (d.classification() == null || d.classification().isBlank()) out.add(Flag.NO_CLASSIFICATION);
        if (d.supportExpiry() != null && d.supportExpiry().isBefore(today)) out.add(Flag.SUPPORT_EXPIRED);
        if (PERSONAL.contains(d.kind()) && "IN_USE".equals(d.status()) && !d.custodian()) out.add(Flag.NO_CUSTODIAN);
        if (("DESKTOPS_LAPTOPS".equals(d.kind()) || "SERVERS_STORAGE".equals(d.kind())) && (d.hostname() == null || d.hostname().isBlank())) {
            out.add(Flag.NO_HOSTNAME);
        }
        if (duplicateIp) out.add(Flag.DUPLICATE_IP);
        if (duplicateHostname) out.add(Flag.DUPLICATE_HOSTNAME);
        return out;
    }

    /** The values (case and spaces ignored) found more than once. */
    public static Set<String> duplicates(Collection<String> values) {
        Map<String, Integer> seen = new HashMap<>();
        for (String v : values) {
            if (v == null || v.isBlank()) continue;
            seen.merge(v.strip().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        Set<String> out = new HashSet<>();
        seen.forEach((k, n) -> {
            if (n > 1) out.add(k);
        });
        return out;
    }

    public static String key(String v) {
        return v == null || v.isBlank() ? null : v.strip().toLowerCase(Locale.ROOT);
    }

    public static LicenceState licence(LocalDate expiry, LocalDate today) {
        if (expiry == null) return LicenceState.NO_EXPIRY;
        if (expiry.isBefore(today)) return LicenceState.EXPIRED;
        if (!expiry.isAfter(today.plusDays(LICENCE_WARNING_DAYS))) return LicenceState.EXPIRING;
        return LicenceState.VALID;
    }

    /** Free seats: seats less those in use (negative when over-assigned); null when the licence names no seat count. */
    public static Integer free(Integer seats, int used) {
        return seats == null ? null : seats - used;
    }

    /** WIPE-2026-00001. */
    public static String wipeNumber(int year, long n) {
        return "WIPE-" + year + "-" + String.format(Locale.ROOT, "%05d", n);
    }

    /** A date field's value (yyyy-MM-dd), or null. */
    public static LocalDate date(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** A whole number field's value, or null. */
    public static Integer integer(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return new java.math.BigDecimal(value.strip()).intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    public static String text(String value, int max, String code) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        if (v.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return v;
    }

    public static String required(String value, int max, String code, String message) {
        String v = text(value, max, "TEXT_TOO_LONG");
        if (v == null) throw new ApiError(HttpStatus.BAD_REQUEST, message, code);
        return v;
    }
}
