package com.pointregister.movement.domain;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.util.Locale;
import java.util.regex.Pattern;

/** Checks and tidies a third party's details before they are saved; 400 with a field code otherwise. */
public final class ThirdPartyRules {
    public static final int MAX_NAME = 200;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");
    /** Digits with an optional leading +, and the spaces, dashes, dots and brackets people type. */
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ()\\-.]{6,30}$");

    private ThirdPartyRules() {
    }

    public static String name(String input) {
        String name = trimToNull(input);
        if (name == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the third party's name.", "NAME_REQUIRED");
        if (name.length() > MAX_NAME) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The name is at most " + MAX_NAME + " characters.", "NAME_TOO_LONG");
        }
        return name;
    }

    /** Null or empty clears it. */
    public static String email(String input) {
        String email = trimToNull(input);
        if (email == null) return null;
        email = email.toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a valid email address.", "EMAIL_INVALID");
        }
        return email;
    }

    /** Kept as typed (landlines and foreign numbers too), once it looks like a phone number. */
    public static String phone(String input) {
        String phone = trimToNull(input);
        if (phone == null) return null;
        long digits = phone.chars().filter(Character::isDigit).count();
        if (!PHONE.matcher(phone).matches() || digits < 6 || digits > 15) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a valid phone number.", "PHONE_INVALID");
        }
        return phone;
    }

    /** A free-text field: trimmed, null when empty, 400 {@code code} past {@code max} characters. */
    public static String text(String input, int max, String what, String code) {
        String value = trimToNull(input);
        if (value != null && value.length() > max) {
            throw new ApiError(HttpStatus.BAD_REQUEST, what + " is at most " + max + " characters.", code);
        }
        return value;
    }

    static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
