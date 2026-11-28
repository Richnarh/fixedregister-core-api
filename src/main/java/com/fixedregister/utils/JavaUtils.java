package com.fixedregister.utils;

import com.github.f4b6a3.uuid.UuidCreator;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.*;

/**
 * General helpers, carried over from Bluekios: ids, codes, tokens, hashing and bean copying between DTOs and
 * entities.
 */
public final class JavaUtils {
    private static final SecureRandom RANDOM = new SecureRandom();
    /** Crockford Base32 without I, L, O and U, so a code is easy to read aloud. */
    private static final char[] CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    private JavaUtils() {
    }

    /** A new UUID v7 (time-ordered), the id of every row. */
    public static UUID genId() {
        return UuidCreator.getTimeOrderedEpoch();
    }

    /** {@code size} random Crockford Base32 characters, e.g. for organisation codes. */
    public static String crockford(int size) {
        StringBuilder sb = new StringBuilder(size);
        for (int i = 0; i < size; i++) sb.append(CROCKFORD[RANDOM.nextInt(CROCKFORD.length)]);
        return sb.toString();
    }

    public static String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf(".") + 1);
    }

    public static String sanitizeFilename(String filename) {
        if (filename == null) return "file";
        return filename.replaceAll("[^a-zA-Z0-9.\\-_]", "_");
    }

    /** A 6-digit one-time code. */
    public static String getOtp() {
        return String.valueOf(100000 + RANDOM.nextInt(900000));
    }

    /** A random 256-bit token, hex encoded (refresh tokens, email links). */
    public static String generateRandomToken() {
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        return HexFormat.of().formatHex(randomBytes);
    }

    /** SHA-256 of the text, hex encoded: how tokens and codes are stored. */
    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Compares two strings in constant time (hashes of secrets). */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isNotNullOrEmpty(String str) {
        return str != null && !str.isBlank();
    }

    public static String trimToNull(String str) {
        if (str == null) return null;
        String t = str.trim();
        return t.isEmpty() ? null : t;
    }

    public static Integer toInteger(String str) {
        if (str == null || str.isBlank()) return null;
        try {
            return Integer.parseInt(str.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String capitalizeOnlyFirst(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.substring(0, 1).toUpperCase(Locale.ROOT) + str.substring(1).toLowerCase(Locale.ROOT);
    }

    public static Field[] getAllFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            fields.addAll(Arrays.asList(current.getDeclaredFields()));
            current = current.getSuperclass();
        }
        return fields.toArray(new Field[0]);
    }

    public static Field getField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    /** Copies the properties of {@code source} that are not null onto {@code target}. */
    public static <S, T> T copyNonNull(S source, T target) {
        if (source == null) throw new IllegalArgumentException("Source cannot be null");
        if (target == null) throw new IllegalArgumentException("Target cannot be null");
        BeanUtils.copyProperties(source, target, getNullPropertyNames(source));
        return target;
    }

    /** Like {@link #copyNonNull}, but never copies the {@code ignored} properties (ids, versions, tenant ids). */
    public static <S, T> T copyNonNull(S source, T target, String... ignored) {
        if (source == null) throw new IllegalArgumentException("Source cannot be null");
        if (target == null) throw new IllegalArgumentException("Target cannot be null");
        Set<String> skip = new HashSet<>(Arrays.asList(getNullPropertyNames(source)));
        skip.addAll(Arrays.asList(ignored));
        BeanUtils.copyProperties(source, target, skip.toArray(new String[0]));
        return target;
    }

    private static String[] getNullPropertyNames(Object source) {
        final BeanWrapper src = new BeanWrapperImpl(source);
        java.beans.PropertyDescriptor[] pds = src.getPropertyDescriptors();
        Set<String> emptyNames = new HashSet<>();
        for (java.beans.PropertyDescriptor pd : pds) {
            if (pd.getReadMethod() == null) continue;
            Object srcValue = src.getPropertyValue(pd.getName());
            if (srcValue == null) {
                emptyNames.add(pd.getName());
            }
        }
        return emptyNames.toArray(new String[0]);
    }

    public static <T> T copy(Object source, T target) {
        if (source == null) throw new IllegalArgumentException("Source cannot be null");
        if (target == null) throw new IllegalArgumentException("Target cannot be null");
        BeanUtils.copyProperties(source, target);
        return target;
    }
}
