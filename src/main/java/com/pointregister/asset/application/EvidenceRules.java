package com.pointregister.asset.application;

import com.pointregister.media.domain.Media;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Which evidence an event needs, and whether it has it. Pure: the caller loads the rules, the asset's sector and
 * category path, and the kinds of the locked files on each event.
 * <p>
 * How rules combine: every rule that covers an event must hold on its own; they are not added up. A rule for any kind
 * counts every locked file of the event, including the ones that also meet a rule for a kind (one photo meets both
 * "1 photo" and "1 file of any kind"). A rule covers only events from its creation on: a new rule never turns past
 * events incomplete.
 */
public final class EvidenceRules {
    /**
     * The ledger's event types a rule may name: the register's, custody, condition and damage, movements and exits.
     * Media events, stock-take counts and cancellations are records of other steps, never evidence of their own.
     */
    public static final List<String> EVENT_TYPES = List.of("REGISTERED", "UPDATED", "ASSIGNED", "RETURNED", "CHECKED_OUT",
            "CHECKED_IN", "MOVED", "CONDITION_CHANGED", "STATUS_CHANGED", "DAMAGE_REPORTED", "DAMAGE_RESOLVED", "FOUND",
            "MOVEMENT_DISPATCHED", "MOVEMENT_RECEIVED", "SENT_TO_THIRD_PARTY", "RETURNED_FROM_THIRD_PARTY", "REPORTED_SHORT",
            "EXIT_REQUESTED", "DISPOSED");

    private EvidenceRules() {
    }

    /**
     * A rule as the checks see it. {@code sectorCode} null: every sector; {@code categoryPath} null: every category
     * (otherwise the ltree path of the rule's category); {@code kind} null: any kind of file; {@code since}: when the
     * rule was created (events before it are not covered; null: all events).
     */
    public record Rule(UUID id, String sectorCode, String categoryPath, String eventType, Media.Kind kind, int minCount,
                       String description, OffsetDateTime since) {
    }

    /** One rule on one event: how many files it needs and how many the event has. */
    public record Check(UUID ruleId, String description, Media.Kind kind, int minCount, int have, boolean met) {
    }

    /** Whether the rule covers an event of this type and time on an asset of this sector and category (path). */
    public static boolean applies(Rule rule, String sectorCode, String categoryPath, String eventType, OffsetDateTime occurredAt) {
        if (!rule.eventType().equals(eventType)) return false;
        if (rule.since() != null && occurredAt != null && occurredAt.isBefore(rule.since())) return false;
        if (rule.sectorCode() != null && !rule.sectorCode().equals(sectorCode)) return false;
        if (rule.categoryPath() == null) return true;
        return categoryPath != null && (categoryPath.equals(rule.categoryPath()) || categoryPath.startsWith(rule.categoryPath() + "."));
    }

    /** The checks of the rules that cover the event, given the kinds of its locked files. */
    public static List<Check> check(List<Rule> rules, String sectorCode, String categoryPath, String eventType,
                                    OffsetDateTime occurredAt, List<Media.Kind> lockedFiles) {
        Map<Media.Kind, Integer> byKind = new EnumMap<>(Media.Kind.class);
        for (Media.Kind k : lockedFiles) byKind.merge(k, 1, Integer::sum);
        List<Check> out = new ArrayList<>();
        for (Rule r : rules) {
            if (!applies(r, sectorCode, categoryPath, eventType, occurredAt)) continue;
            int have = r.kind() == null ? lockedFiles.size() : byKind.getOrDefault(r.kind(), 0);
            out.add(new Check(r.id(), r.description(), r.kind(), r.minCount(), have, have >= r.minCount()));
        }
        return out;
    }

    /** Whether an event of this type can need evidence at all (MEDIA_ATTACHED and MEDIA_LOCKED never do). */
    public static boolean eligible(String eventType) {
        return EVENT_TYPES.contains(eventType);
    }

    /** 400 {@code EVENT_TYPE_INVALID} for a type no rule can name. */
    public static String eventType(String type) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!EVENT_TYPES.contains(t)) {
            throw new com.pointregister.exception.ApiError(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "A rule names one of " + String.join(", ", EVENT_TYPES) + ".", "EVENT_TYPE_INVALID");
        }
        return t;
    }

    /** 400 {@code MIN_COUNT_INVALID} outside 1 to 10. */
    public static int minCount(Integer n) {
        int v = n == null ? 1 : n;
        if (v < 1 || v > 10) {
            throw new com.pointregister.exception.ApiError(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "A rule asks for 1 to 10 files.", "MIN_COUNT_INVALID");
        }
        return v;
    }
}
