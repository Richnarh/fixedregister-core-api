package com.pointregister.view.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.util.*;
import java.util.regex.Pattern;

/** Names, columns and versions of saved views. No database, no Spring. */
public final class SavedViewRules {
    /** The asset list's own columns a view may show, besides {@code attr:<field key>}. */
    public static final Set<String> COLUMNS = Set.of("code", "tagCode", "name", "sector", "category", "branch", "location",
            "custodian", "status", "acquiredCondition", "currentCondition", "acquisitionDate", "acquisitionCost", "supplier",
            "invoiceNumber", "createdAt", "updatedAt");
    private static final Pattern ATTRIBUTE = Pattern.compile("attr:[a-z][a-z0-9_]{1,39}");
    static final int MAX_COLUMNS = 30;

    private SavedViewRules() {
    }

    /** The trimmed name, 1 to 80 characters; 400 {@code NAME_REQUIRED} or {@code NAME_TOO_LONG}. */
    public static String name(String name) {
        String value = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (value.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the view.", "NAME_REQUIRED");
        if (value.length() > 80) throw new ApiError(HttpStatus.BAD_REQUEST, "Keep the name under 80 characters.", "NAME_TOO_LONG");
        return value;
    }

    /** The columns in order, without repeats; 400 {@code COLUMN_UNKNOWN} for one not in {@link #COLUMNS} or attr:key. */
    public static List<String> columns(List<String> columns) {
        if (columns == null) return List.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String c : columns) {
            String key = c == null ? "" : c.strip();
            if (!COLUMNS.contains(key) && !ATTRIBUTE.matcher(key).matches()) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "There is no column '" + key + "'.", "COLUMN_UNKNOWN");
            }
            out.add(key);
        }
        if (out.size() > MAX_COLUMNS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Show at most " + MAX_COLUMNS + " columns.", "TOO_MANY_COLUMNS");
        }
        return List.copyOf(out);
    }

    /** Writes send the version they read: 400 {@code VERSION_REQUIRED}, 409 {@code VERSION_CONFLICT}. */
    public static void checkVersion(long current, Long sent) {
        if (sent == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (sent != current) {
            throw new ApiError(HttpStatus.CONFLICT, "This view was changed elsewhere. Reload it and try again.", "VERSION_CONFLICT");
        }
    }
}
