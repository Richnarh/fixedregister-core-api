package com.pointregister.catalogue.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * When a category or field may be deleted (the Phase 4 note): only one of the organisation's own that was never used.
 * One that came from the sector template is hidden instead, never deleted; one in use is archived (hidden), so asset
 * history, reports and "as at" inventory stay right. No database, no Spring.
 */
public final class CatalogueDeleteRules {
    private CatalogueDeleteRules() {
    }

    /** Why a delete is refused: the template's, or in use. */
    public enum Block { TEMPLATE, IN_USE }

    /**
     * What the Delete button needs: {@code deletable}, else why ({@code blockedBy}) with a sentence for the button
     * ("Used by 12 assets") and the uses behind it.
     */
    public record DeleteCheck(boolean deletable, Block blockedBy, String reason, List<CatalogueUsage.Use> uses) {
    }

    public static DeleteCheck check(boolean fromTemplate, List<CatalogueUsage.Use> uses, String kind) {
        if (fromTemplate) {
            return new DeleteCheck(false, Block.TEMPLATE, "This " + kind + " comes with the sector: hide it instead.", List.of());
        }
        List<CatalogueUsage.Use> used = uses == null ? List.of() : uses.stream().filter(u -> u.count() > 0).toList();
        if (used.isEmpty()) return new DeleteCheck(true, null, null, List.of());
        List<String> parts = new ArrayList<>();
        for (CatalogueUsage.Use u : used) parts.add(u.label());
        return new DeleteCheck(false, Block.IN_USE, "Used by " + join(parts) + ".", used);
    }

    /** 409 {@code TEMPLATE_NOT_DELETABLE} or {@code <KIND>_IN_USE} (the uses in {@code data}) unless deletable. */
    public static void requireDeletable(DeleteCheck check, String kindCode) {
        if (check.deletable()) return;
        if (check.blockedBy() == Block.TEMPLATE) {
            throw new ApiError(HttpStatus.CONFLICT, check.reason(), "TEMPLATE_NOT_DELETABLE");
        }
        throw new ApiError(HttpStatus.CONFLICT, check.reason() + " Archive it instead.", kindCode + "_IN_USE",
                Map.of("uses", check.uses()));
    }

    /** 400 {@code CONFIRM_NAME_MISMATCH} unless {@code typed} is the name (spaces around and letter case aside). */
    public static void requireName(String typed, String name) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty() || !t.toLowerCase(Locale.ROOT).equals(name.trim().toLowerCase(Locale.ROOT))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Type the name exactly to confirm: " + name.trim(), "CONFIRM_NAME_MISMATCH");
        }
    }

    /** "a", "a and b", "a, b and c". */
    static String join(List<String> parts) {
        if (parts.size() == 1) return parts.getFirst();
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
    }

    /** "1 asset", "12 assets". */
    public static String count(long n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
