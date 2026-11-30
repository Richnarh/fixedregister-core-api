package com.pointregister.transfer.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import com.pointregister.transfer.domain.OrgTransfer;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/** Transfer decisions that need no database: the lifecycle, approvals, what can be sent and what is shared. */
public final class TransferRules {
    public static final int NOTE_MAX = 2000;
    public static final int MAX_ITEMS = 500;

    private TransferRules() {
    }

    // ---- the lifecycle

    /** Where each status may go (the spec's lifecycle table). */
    public static final Map<OrgTransfer.Status, Set<OrgTransfer.Status>> NEXT;

    static {
        Map<OrgTransfer.Status, Set<OrgTransfer.Status>> m = new EnumMap<>(OrgTransfer.Status.class);
        m.put(OrgTransfer.Status.DRAFT, EnumSet.of(OrgTransfer.Status.PENDING_SENDER_APPROVAL, OrgTransfer.Status.CANCELLED));
        m.put(OrgTransfer.Status.PENDING_SENDER_APPROVAL, EnumSet.of(OrgTransfer.Status.PENDING_RECEIVER, OrgTransfer.Status.DRAFT,
                OrgTransfer.Status.CANCELLED));
        m.put(OrgTransfer.Status.PENDING_RECEIVER, EnumSet.of(OrgTransfer.Status.ACCEPTED, OrgTransfer.Status.CHANGES_REQUESTED,
                OrgTransfer.Status.REJECTED, OrgTransfer.Status.EXPIRED, OrgTransfer.Status.CANCELLED));
        m.put(OrgTransfer.Status.CHANGES_REQUESTED, EnumSet.of(OrgTransfer.Status.PENDING_SENDER_APPROVAL, OrgTransfer.Status.CANCELLED));
        m.put(OrgTransfer.Status.ACCEPTED, EnumSet.of(OrgTransfer.Status.IN_TRANSIT, OrgTransfer.Status.COMPLETED,
                OrgTransfer.Status.CANCELLED));
        m.put(OrgTransfer.Status.IN_TRANSIT, EnumSet.of(OrgTransfer.Status.COMPLETED));
        for (OrgTransfer.Status s : EnumSet.of(OrgTransfer.Status.COMPLETED, OrgTransfer.Status.REJECTED, OrgTransfer.Status.CANCELLED,
                OrgTransfer.Status.EXPIRED)) {
            m.put(s, EnumSet.noneOf(OrgTransfer.Status.class));
        }
        NEXT = Collections.unmodifiableMap(m);
    }

    /** Statuses that hold the transfer's assets (submitted and not closed). */
    public static final Set<OrgTransfer.Status> OPEN = EnumSet.of(OrgTransfer.Status.PENDING_SENDER_APPROVAL,
            OrgTransfer.Status.PENDING_RECEIVER, OrgTransfer.Status.CHANGES_REQUESTED, OrgTransfer.Status.ACCEPTED,
            OrgTransfer.Status.IN_TRANSIT);

    /** Statuses the sender may still edit in (the draft, or after the receiver asked for changes). */
    public static final Set<OrgTransfer.Status> EDITABLE = EnumSet.of(OrgTransfer.Status.DRAFT, OrgTransfer.Status.CHANGES_REQUESTED);

    /** 409 {@code TRANSFER_WRONG_STATUS} unless the transfer may go from {@code from} to {@code to}. */
    public static void requireMove(OrgTransfer.Status from, OrgTransfer.Status to) {
        if (!NEXT.get(from).contains(to)) {
            throw new ApiError(HttpStatus.CONFLICT, "This transfer is " + label(from) + ": it cannot become " + label(to) + ".",
                    "TRANSFER_WRONG_STATUS");
        }
    }

    /** 409 {@code TRANSFER_WRONG_STATUS} unless the status is one of these. */
    public static void requireStatus(OrgTransfer.Status status, Set<OrgTransfer.Status> allowed) {
        if (!allowed.contains(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "This transfer is " + label(status) + ".", "TRANSFER_WRONG_STATUS");
        }
    }

    static String label(OrgTransfer.Status s) {
        return s.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** The status as the two sides see it: a transfer waiting for the receiver past its date has expired. */
    public static OrgTransfer.Status effective(OrgTransfer.Status status, OffsetDateTime expiresAt, OffsetDateTime now) {
        return status == OrgTransfer.Status.PENDING_RECEIVER && expiresAt != null && !expiresAt.isAfter(now)
                ? OrgTransfer.Status.EXPIRED : status;
    }

    // ---- approvals

    /**
     * How many sender approvers a transfer needs: the setting (1 or 2), and 2 when its value is above the threshold.
     * The value is the price, else the cost of its assets.
     */
    public static int approversNeeded(int setting, BigDecimal threshold, BigDecimal value) {
        if (setting >= 2) return 2;
        if (threshold != null && value != null && value.compareTo(threshold) > 0) return 2;
        return 1;
    }

    /**
     * Whether this approval completes the sender's approval: {@code approvers} are the distinct members who approved
     * in this round, this one included. The creator may be one of two approvers, never the only one.
     */
    public static boolean approvalComplete(Set<UUID> approvers, UUID creator, int needed) {
        if (approvers.size() < needed) return false;
        return approvers.stream().anyMatch(a -> !a.equals(creator));
    }

    /** 409 {@code ALREADY_DECIDED} for a second decision by the same member in a round; {@code SELF_APPROVAL} for a creator who would be the only approver. */
    public static void requireApprover(Set<UUID> approvedThisRound, UUID me, UUID creator, int needed) {
        if (approvedThisRound.contains(me)) {
            throw new ApiError(HttpStatus.CONFLICT, "You have already approved this transfer.", "ALREADY_DECIDED");
        }
        if (me.equals(creator) && needed < 2) {
            throw new ApiError(HttpStatus.CONFLICT, "Someone other than the creator must approve this transfer.", "SELF_APPROVAL");
        }
    }

    // ---- what can be sent

    /** Statuses an asset may be sent in. */
    public static final Set<Asset.Status> SENDABLE = EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR);

    /** 409 {@code ASSET_NOT_TRANSFERABLE} unless the asset is on site (not in transit, missing, with a third party or gone). */
    public static void requireSendable(Asset.Status status, String code) {
        if (!SENDABLE.contains(status)) {
            throw new ApiError(HttpStatus.CONFLICT, (code == null ? "An asset" : code) + " cannot be transferred while "
                    + status.name().toLowerCase(Locale.ROOT).replace('_', ' ') + ".", "ASSET_NOT_TRANSFERABLE");
        }
    }

    // ---- what is shared

    /** What the sender chose to share for an asset; the spec's defaults for what is not said. */
    public record Share(boolean specifications, Set<String> hiddenFields, boolean cost, boolean maintenance) {
        public static Share defaults() {
            return new Share(true, Set.of(), false, false);
        }
    }

    /** Attribute keys that identify an asset: always shared. */
    public static final Set<String> IDENTITY_KEYS = Set.of("make", "brand", "model", "serial_number", "chassis_number",
            "registration_number", "manufacture_year", "year_of_manufacture", "year");

    /**
     * The snapshot the receiver sees: identity, condition and the sender's codes always; the specifications (each
     * field unless hidden), the cost, purchase date and supplier, and the maintenance summary when shared. Internal
     * notes, custodian, location and history are never in it.
     */
    public static Map<String, Object> snapshot(Map<String, Object> asset, Map<String, Object> attributes, Share share,
                                               List<Map<String, Object>> maintenance) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", asset.get("name"));
        s.put("categoryName", asset.get("categoryName"));
        s.put("sectorCode", asset.get("sectorCode"));
        s.put("externalCode", asset.get("code"));
        s.put("externalTagCode", asset.get("tagCode"));
        s.put("condition", asset.get("currentCondition"));
        s.put("acquiredCondition", asset.get("acquiredCondition"));
        Map<String, Object> identity = new LinkedHashMap<>();
        Map<String, Object> specifications = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : new TreeMap<>(attributes).entrySet()) {
            if (IDENTITY_KEYS.contains(e.getKey())) identity.put(e.getKey(), e.getValue());
            else if (share.specifications() && !share.hiddenFields().contains(e.getKey())) specifications.put(e.getKey(), e.getValue());
        }
        s.put("identity", identity);
        if (share.specifications()) s.put("specifications", specifications);
        if (share.cost()) {
            Map<String, Object> cost = new LinkedHashMap<>();
            cost.put("acquisitionCost", asset.get("acquisitionCost"));
            cost.put("currency", asset.get("currency"));
            cost.put("acquisitionDate", asset.get("acquisitionDate"));
            cost.put("supplier", asset.get("supplier"));
            s.put("cost", cost);
        }
        if (share.maintenance()) s.put("maintenance", maintenance == null ? List.of() : maintenance);
        return s;
    }

    /** Whether a file is shared unless the sender says otherwise: photos and documents yes, except invoices; videos no. */
    public static boolean sharedByDefault(String kind, String fileName) {
        if ("VIDEO".equals(kind)) return false;
        if ("DOCUMENT".equals(kind)) {
            String n = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
            return !(n.contains("invoice") || n.contains("receipt"));
        }
        return true;
    }

    // ---- fields

    /** A note as stored, null when blank; 400 {@code NOTE_TOO_LONG}. */
    public static String note(String note, int max) {
        if (note == null || note.isBlank()) return null;
        String n = note.trim();
        if (n.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", "NOTE_TOO_LONG");
        return n;
    }

    /** 400 {@code PRICE_INVALID} for a negative price or more than 2 decimals; null stays null. */
    public static BigDecimal money(BigDecimal value) {
        if (value == null) return null;
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2 || value.precision() - value.scale() > 16) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an amount of 0 or more, with at most 2 decimals.", "PRICE_INVALID");
        }
        return value;
    }

    /** TR-2026-00001. */
    public static String number(int year, long n) {
        return String.format("TR-%d-%05d", year, n);
    }

    /** 400 {@code PRICE_SHARES_INVALID} when the item shares of a priced transfer do not add up to its price. */
    public static void requireShares(BigDecimal price, List<BigDecimal> shares) {
        if (price == null) return;
        if (shares.stream().allMatch(Objects::isNull)) return;
        BigDecimal sum = shares.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(price) != 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The items' price shares add up to " + sum.toPlainString() + ", not the price "
                    + price.toPlainString() + ".", "PRICE_SHARES_INVALID");
        }
    }

    /**
     * Each item's price share: as given, or, when none is given, the price split by the items' cost (equally when they
     * have none), rounded down to 2 decimals with the remainder on the last item.
     */
    public static List<BigDecimal> splitPrice(BigDecimal price, List<BigDecimal> costs) {
        int n = costs.size();
        List<BigDecimal> out = new ArrayList<>();
        if (price == null || n == 0) {
            for (int i = 0; i < n; i++) out.add(null);
            return out;
        }
        BigDecimal total = costs.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal given = BigDecimal.ZERO;
        for (int i = 0; i < n; i++) {
            BigDecimal share;
            if (i == n - 1) {
                share = price.subtract(given);
            } else if (total.signum() > 0) {
                BigDecimal c = costs.get(i) == null ? BigDecimal.ZERO : costs.get(i);
                // rounded down, so the shares before the last never pass the price and the last is never negative
                share = price.multiply(c).divide(total, 2, java.math.RoundingMode.DOWN);
            } else {
                share = price.divide(BigDecimal.valueOf(n), 2, java.math.RoundingMode.DOWN);
            }
            given = given.add(share);
            out.add(share);
        }
        return out;
    }
}
