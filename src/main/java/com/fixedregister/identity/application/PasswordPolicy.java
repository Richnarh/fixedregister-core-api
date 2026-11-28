package com.fixedregister.identity.application;

import com.fixedregister.exception.ApiError;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Passwords need at least 10 characters and must not be on the common-password list. */
@Component
public class PasswordPolicy {
    public static final int MIN_LENGTH = 10;
    private static final int MAX_LENGTH = 128;

    private final Set<String> common = new HashSet<>();

    public PasswordPolicy() throws IOException {
        ClassPathResource list = new ClassPathResource("security/common-passwords.txt");
        if (list.exists()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(list.getInputStream(), StandardCharsets.UTF_8))) {
                reader.lines().map(String::trim).filter(s -> !s.isEmpty() && !s.startsWith("#"))
                        .map(s -> s.toLowerCase(Locale.ROOT)).forEach(common::add);
            }
        }
    }

    public void check(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Use at least " + MIN_LENGTH + " characters for your password.", "PASSWORD_TOO_SHORT");
        }
        if (password.length() > MAX_LENGTH) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Use at most " + MAX_LENGTH + " characters for your password.", "PASSWORD_TOO_LONG");
        }
        if (common.contains(password.toLowerCase(Locale.ROOT))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This password is too common. Choose another.", "PASSWORD_TOO_COMMON");
        }
    }
}
