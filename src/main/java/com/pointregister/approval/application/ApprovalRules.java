package com.pointregister.approval.application;

import com.pointregister.approval.domain.Approval;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

/** The approval decisions that need no database: which steps a request needs, where it stands, who may decide. */
public final class ApprovalRules {
    public static final int MAX_LEVEL = 5;
    public static final int NOTE_MAX = 1000;
    private static final Pattern KIND = Pattern.compile("^[A-Z][A-Z_]{1,39}$");

    private ApprovalRules() {
    }

    /** An active rule, as far as choosing steps goes. */
    public record Rule(UUID id, String kind, BigDecimal minValue, int level, String approverRole) {
    }

    /** One step a request needs. */
    public record Step(UUID ruleId, int level, String approverRole) {
    }

    /**
     * The steps a request of this kind and value needs, by level. A rule applies when its kind is null or the
     * request's, and the value (0 when unknown) is at least its minimum. Of several rules on one level, the one with
     * the highest minimum decides who approves (the most specific); a kind-specific rule wins a tie.
     */
    public static List<Step> steps(List<Rule> rules, String kind, BigDecimal value) {
        BigDecimal v = value == null ? BigDecimal.ZERO : value;
        Map<Integer, Rule> byLevel = new TreeMap<>();
        for (Rule r : rules) {
            if (r.kind() != null && !r.kind().equals(kind)) continue;
            if (v.compareTo(r.minValue()) < 0) continue;
            byLevel.merge(r.level(), r, ApprovalRules::moreSpecific);
        }
        return byLevel.values().stream().map(r -> new Step(r.id(), r.level(), r.approverRole())).toList();
    }

    private static Rule moreSpecific(Rule a, Rule b) {
        int c = a.minValue().compareTo(b.minValue());
        if (c != 0) return c > 0 ? a : b;
        if ((a.kind() == null) != (b.kind() == null)) return a.kind() != null ? a : b;
        return a;
    }

    /** Where a request stands, from its steps. */
    public enum Outcome { APPROVED, PENDING, REJECTED, CANCELLED }

    /** APPROVED with no steps or all approved; REJECTED or CANCELLED when any is; PENDING otherwise. */
    public static Outcome outcome(List<Approval.Status> steps) {
        if (steps.contains(Approval.Status.REJECTED)) return Outcome.REJECTED;
        if (steps.contains(Approval.Status.CANCELLED)) return Outcome.CANCELLED;
        if (steps.contains(Approval.Status.PENDING)) return Outcome.PENDING;
        return Outcome.APPROVED;
    }

    /**
     * Whether this member may decide a step: never their own request (409 {@code SELF_APPROVAL}); with an approver role,
     * only that role or the Owner (403 {@code APPROVER_ROLE_REQUIRED}).
     */
    public static void requireApprover(String approverRole, UUID requestedBy, UUID membershipId, String role) {
        requireApprover(approverRole, requestedBy, membershipId, role, false);
    }

    /**
     * As above, except that a requester who is the only member able to decide the step ({@code nobodyElse}: e.g. the
     * Owner of a one-person organisation) may approve their own request, so it is never stuck.
     */
    public static void requireApprover(String approverRole, UUID requestedBy, UUID membershipId, String role, boolean nobodyElse) {
        if (requestedBy != null && requestedBy.equals(membershipId) && !nobodyElse) {
            throw new ApiError(HttpStatus.CONFLICT, "Someone else must approve your own request.", "SELF_APPROVAL");
        }
        if (approverRole != null && !approverRole.equals(role) && !"OWNER".equals(role)) {
            throw new ApiError(HttpStatus.FORBIDDEN, "This step is for the " + approverRole.replace('_', ' ').toLowerCase(Locale.ROOT)
                    + " role.", "APPROVER_ROLE_REQUIRED");
        }
    }

    // ---- rule fields

    /** 400 {@code LEVEL_INVALID} outside 1 to {@value #MAX_LEVEL}; 1 when null. */
    public static int level(Integer level) {
        if (level == null) return 1;
        if (level < 1 || level > MAX_LEVEL) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A level is from 1 to " + MAX_LEVEL + ".", "LEVEL_INVALID");
        }
        return level;
    }

    /** 400 {@code MIN_VALUE_INVALID} when negative or with more than 2 decimals; 0 when null. */
    public static BigDecimal minValue(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO;
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2 || value.precision() - value.scale() > 12) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a value of 0 or more, with at most 2 decimals.", "MIN_VALUE_INVALID");
        }
        return value.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    /** The kind as stored (upper case), null when blank; 400 {@code KIND_INVALID} when not one of {@code allowed}. */
    public static String kind(String kind, Set<String> allowed) {
        if (kind == null || kind.isBlank()) return null;
        String k = kind.trim().toUpperCase(Locale.ROOT);
        if (!KIND.matcher(k).matches() || !allowed.contains(k)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose one of " + String.join(", ", new TreeSet<>(allowed)) + ".", "KIND_INVALID");
        }
        return k;
    }

    /** The note as stored, null when blank; 400 {@code NOTE_TOO_LONG}. */
    public static String note(String note) {
        if (note == null || note.isBlank()) return null;
        String n = note.trim();
        if (n.length() > NOTE_MAX) throw new ApiError(HttpStatus.BAD_REQUEST, "A note is at most " + NOTE_MAX + " characters.", "NOTE_TOO_LONG");
        return n;
    }
}
