package com.pointregister.transfer.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

import java.util.*;
import java.util.function.Function;

/** The hand-over's decisions that need no database: which item a scan names, and what the receiver's lines say. */
final class HandoverRules {
    private HandoverRules() {
    }

    /**
     * The codes printed on an item's asset, as the snapshot keeps them (the sender's asset code and tag code), upper-
     * cased. The sender's assets are held from submission, so these are still their codes at dispatch.
     */
    static List<String> codes(JsonNode snapshot) {
        List<String> out = new ArrayList<>();
        if (snapshot == null) return out;
        for (String key : List.of("externalCode", "externalTagCode")) {
            JsonNode v = snapshot.get(key);
            if (v != null && v.isString() && !v.asString().isBlank()) out.add(v.asString().trim().toUpperCase(Locale.ROOT));
        }
        return out;
    }

    /**
     * Each line matched to its item, in the order given: by {@code itemId}, else by a code printed on the asset.
     * {@code codesByItem} holds every item of the transfer (its codes, possibly none). 400 {@code ITEM_UNKNOWN} (the
     * ids or codes in {@code data}) for a line naming no item of the transfer, {@code CODE_AMBIGUOUS} for a code printed
     * on several of its assets, {@code ITEMS_INVALID} for a line naming nothing or an item named twice.
     */
    static <T> LinkedHashMap<UUID, T> match(Map<UUID, List<String>> codesByItem, List<T> lines, Function<T, UUID> itemId,
                                           Function<T, String> code) {
        Map<String, UUID> byCode = new HashMap<>();
        Set<String> shared = new HashSet<>();
        codesByItem.forEach((item, codes) -> codes.forEach(c -> {
            UUID before = byCode.putIfAbsent(c, item);
            if (before != null && !before.equals(item)) shared.add(c);
        }));
        LinkedHashMap<UUID, T> out = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        for (T line : lines == null ? List.<T>of() : lines) {
            if (line == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Give each scanned asset.", "ITEMS_INVALID");
            UUID id = itemId.apply(line);
            String c = code.apply(line) == null ? null : code.apply(line).trim().toUpperCase(Locale.ROOT);
            UUID item;
            if (id != null) {
                item = codesByItem.containsKey(id) ? id : null;
                if (item == null) unknown.add(id.toString());
            } else if (c != null && !c.isEmpty()) {
                // two assets with one code (the sender's codes may be per sector or branch): only the item tells them apart
                if (shared.contains(c)) {
                    throw new ApiError(HttpStatus.BAD_REQUEST, "Several assets of this transfer have the code " + c
                            + ": choose the asset from the list.", "CODE_AMBIGUOUS", Map.of("scans", List.of(c)));
                }
                item = byCode.get(c);
                if (item == null) unknown.add(c);
            } else {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Give each scanned asset's item or code.", "ITEMS_INVALID");
            }
            if (item != null && out.put(item, line) != null) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Each asset once.", "ITEMS_INVALID", Map.of("itemIds", List.of(item)));
            }
        }
        if (!unknown.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Some scans are not assets of this transfer.", "ITEM_UNKNOWN",
                    Map.of("scans", unknown));
        }
        return out;
    }

    /** What the receiver's scan in says of an item. */
    enum Outcome { RECEIVED, SHORT, REFUSED }

    /**
     * Checks a receipt line: a short item has no condition at receipt (400 {@code CONDITION_NOT_ALLOWED}); a refused one
     * says why (400 {@code NOTE_REQUIRED}). The note is at most 1000 characters (400 {@code NOTE_TOO_LONG}). Returns the
     * note as stored.
     */
    static String checkLine(Outcome outcome, boolean hasCondition, String note) {
        String n = TransferRules.note(note, 1000);
        if (outcome == Outcome.SHORT && hasCondition) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset that did not arrive has no condition.", "CONDITION_NOT_ALLOWED");
        }
        if (outcome == Outcome.REFUSED && n == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the asset is refused.", "NOTE_REQUIRED");
        }
        return n;
    }

    /** A phone's position: both or neither, within range (400 {@code GPS_INVALID}). */
    static void checkPlace(Double latitude, Double longitude) {
        if (latitude == null && longitude == null) return;
        if (latitude == null || longitude == null || latitude.isNaN() || longitude.isNaN() || latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send both the latitude and the longitude, within range.", "GPS_INVALID");
        }
    }

    /** The receiving lineage:the sender's chain (its id and position), the receiver's record one step after it. */
    record Lineage(UUID lineageId, int sequence) {
        Lineage next() {
            return new Lineage(lineageId, sequence + 1);
        }
    }

    /** The certificate's public check code: 24 random URL-safe characters. */
    static String publicCode(java.security.SecureRandom random) {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
