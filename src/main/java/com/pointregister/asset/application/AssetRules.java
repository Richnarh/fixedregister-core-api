package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.*;

/** The asset register's decisions that need no database: branch choice, statuses, codes and change sets. */
public final class AssetRules {
    public static final int CODE_MAX = 60;
    public static final int NAME_MAX = 200;

    private AssetRules() {
    }

    /**
     * The branch a new asset goes to: the one asked for, else the only open branch the person reaches. With several,
     * 400 {@code BRANCH_REQUIRED}; with none, 400 {@code NO_OPEN_BRANCH}.
     */
    public static UUID pickBranch(UUID requested, List<UUID> openReachable) {
        if (requested != null) return requested;
        if (openReachable.size() == 1) return openReachable.getFirst();
        if (openReachable.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "There is no open branch to register the asset in.", "NO_OPEN_BRANCH");
        }
        throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch the asset belongs to.", "BRANCH_REQUIRED");
    }

    /**
     * Statuses only a workflow sets: DISPOSED (exits), TRANSFERRED_OUT (transfers between organisations), IN_TRANSIT and
     * WITH_THIRD_PARTY (movements).
     */
    public static final Set<Asset.Status> WORKFLOW_ONLY = EnumSet.of(Asset.Status.DISPOSED, Asset.Status.TRANSFERRED_OUT,
            Asset.Status.IN_TRANSIT, Asset.Status.WITH_THIRD_PARTY);

    /** Statuses of an asset that has left the organisation: final, read only, out of the inventory and the lists. */
    public static final Set<Asset.Status> GONE = EnumSet.of(Asset.Status.DISPOSED, Asset.Status.TRANSFERRED_OUT);

    /** The gone statuses as SQL, for {@code status NOT IN (...)}. */
    public static final String GONE_SQL = "('DISPOSED', 'TRANSFERRED_OUT')";

    /** Whether the asset has left the organisation (disposed of, or transferred to another one). */
    public static boolean gone(Asset.Status status) {
        return status != null && GONE.contains(status);
    }

    /**
     * The statuses an asset may go to from each status. DISPOSED is final. An asset in transit is received (in use,
     * in store, under repair when damaged) or reported missing; one with a third party comes back (also under repair)
     * or is written off.
     */
    public static final Map<Asset.Status, Set<Asset.Status>> TRANSITIONS;

    static {
        Map<Asset.Status, Set<Asset.Status>> t = new EnumMap<>(Asset.Status.class);
        // an asset on site may also leave by a transfer whose hand-over is immediate (TRANSFERRED_OUT)
        Set<Asset.Status> onSite = EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR,
                Asset.Status.MISSING, Asset.Status.IN_TRANSIT, Asset.Status.WITH_THIRD_PARTY, Asset.Status.DISPOSED,
                Asset.Status.TRANSFERRED_OUT);
        t.put(Asset.Status.IN_USE, onSite);
        t.put(Asset.Status.IN_STORE, onSite);
        t.put(Asset.Status.UNDER_REPAIR, onSite);
        t.put(Asset.Status.MISSING, EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR,
                Asset.Status.DISPOSED));
        // in transit: received (also by the other organisation of a transfer: TRANSFERRED_OUT), or missing
        t.put(Asset.Status.IN_TRANSIT, EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR,
                Asset.Status.MISSING, Asset.Status.TRANSFERRED_OUT));
        t.put(Asset.Status.WITH_THIRD_PARTY, EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR,
                Asset.Status.MISSING, Asset.Status.DISPOSED));
        t.put(Asset.Status.DISPOSED, EnumSet.noneOf(Asset.Status.class));
        t.put(Asset.Status.TRANSFERRED_OUT, EnumSet.noneOf(Asset.Status.class));
        for (Asset.Status s : Asset.Status.values()) {
            if (!t.containsKey(s)) throw new IllegalStateException("No transitions for " + s);
        }
        TRANSITIONS = Collections.unmodifiableMap(t);
    }

    /** Whether an asset may go from one status to the other; staying where it is is always allowed. */
    public static boolean allowed(Asset.Status from, Asset.Status to) {
        return from == to || TRANSITIONS.get(from).contains(to);
    }

    /** 409 {@code STATUS_TRANSITION_NOT_ALLOWED} unless {@link #allowed}. */
    public static void requireTransition(Asset.Status from, Asset.Status to) {
        if (!allowed(from, to)) {
            throw new ApiError(HttpStatus.CONFLICT, "An asset cannot go from " + label(from) + " to " + label(to) + ".",
                    "STATUS_TRANSITION_NOT_ALLOWED");
        }
    }

    private static String label(Asset.Status s) {
        return s.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /**
     * Statuses a registration or an edit may set: not DISPOSED, IN_TRANSIT or WITH_THIRD_PARTY, which only their
     * workflows set (400 {@code STATUS_NOT_ALLOWED}).
     */
    public static Asset.Status settableStatus(Asset.Status status) {
        if (status == Asset.Status.DISPOSED) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset is disposed of through the exit workflow, not an edit.",
                    "STATUS_NOT_ALLOWED");
        }
        if (status == Asset.Status.TRANSFERRED_OUT) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset is transferred out by a transfer to another organisation, not an edit.",
                    "STATUS_NOT_ALLOWED");
        }
        if (WORKFLOW_ONLY.contains(status)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This status is set by a movement, not an edit.", "STATUS_NOT_ALLOWED");
        }
        return status;
    }

    /**
     * An edit's new status: settable (above), and an asset away (in transit, with a third party) comes back only
     * through its movement (409 {@code ASSET_AWAY}); otherwise the transition must be allowed.
     */
    public static Asset.Status editStatus(Asset.Status from, Asset.Status to) {
        // a form sends back the status it read: that is no change
        if (from == to) return to;
        settableStatus(to);
        if (from == Asset.Status.IN_TRANSIT || from == Asset.Status.WITH_THIRD_PARTY) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset is away; it comes back through its movement.", "ASSET_AWAY");
        }
        requireTransition(from, to);
        return to;
    }

    /** A disposed asset is read only. */
    public static void requireEditable(Asset asset) {
        if (gone(asset.getStatus())) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset has left the organisation and can no longer be changed.", "ASSET_DISPOSED");
        }
    }

    /** The code as stored: trimmed, null when blank; 400 {@code CODE_INVALID} when too long or with line breaks. */
    public static String code(String code) {
        if (code == null || code.isBlank()) return null;
        String c = code.trim();
        if (c.length() > CODE_MAX || c.chars().anyMatch(ch -> ch < 0x20)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset code is at most " + CODE_MAX + " characters on one line.", "CODE_INVALID");
        }
        return c;
    }

    /** The name as stored; 400 {@code NAME_REQUIRED} when blank or too long. */
    public static String name(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the asset's name.", "NAME_REQUIRED");
        if (n.length() > NAME_MAX) throw new ApiError(HttpStatus.BAD_REQUEST, "A name is at most " + NAME_MAX + " characters.", "NAME_REQUIRED");
        return n;
    }

    /**
     * What changed between two snapshots of an asset: {@code {"field": [old, new]}} for every field whose value
     * differs, in the snapshot's order. Numbers compare by value (12.50 equals 12.5).
     */
    public static Map<String, List<Object>> diff(Map<String, ?> before, Map<String, ?> after) {
        Map<String, List<Object>> changes = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String key : keys) {
            Object a = before.get(key);
            Object b = after.get(key);
            if (!same(a, b)) changes.put(key, Arrays.asList(a, b));
        }
        return changes;
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof java.math.BigDecimal x && b instanceof java.math.BigDecimal y) return x.compareTo(y) == 0;
        return Objects.equals(a, b);
    }

    /** One row of the All sectors count: assets of a sector, status and currency, and their cost. */
    public record Count(String sectorCode, String status, String currency, long assets, java.math.BigDecimal cost) {
    }

    /**
     * Folds the counts into one summary per sector (every listed sector, in order, even with no assets) and a total.
     * Statuses and currencies are sorted by name.
     */
    public static AssetService.Summary summary(List<String> sectors, List<Count> counts) {
        Map<String, List<Count>> bySector = new LinkedHashMap<>();
        for (String s : sectors) bySector.put(s, new ArrayList<>());
        for (Count c : counts) bySector.computeIfAbsent(c.sectorCode(), k -> new ArrayList<>()).add(c);
        List<AssetService.SectorSummary> out = new ArrayList<>();
        for (Map.Entry<String, List<Count>> e : bySector.entrySet()) out.add(fold(e.getKey(), e.getValue()));
        return new AssetService.Summary(out, fold(null, counts));
    }

    private static AssetService.SectorSummary fold(String sector, List<Count> counts) {
        long assets = 0;
        Map<String, Long> byStatus = new TreeMap<>();
        Map<String, java.math.BigDecimal> cost = new TreeMap<>();
        for (Count c : counts) {
            assets += c.assets();
            byStatus.merge(c.status(), c.assets(), Long::sum);
            if (c.cost() != null && c.cost().signum() != 0) cost.merge(c.currency(), c.cost(), java.math.BigDecimal::add);
        }
        return new AssetService.SectorSummary(sector, assets, byStatus, cost);
    }

    /** How far through its useful life an asset is. */
    public enum AgeBand { NEW, MID_LIFE, LATE_LIFE, BEYOND_LIFE, UNKNOWN }

    /**
     * The age band from the date in service (or acquisition) and the useful life in months: under a quarter of it
     * NEW, under three quarters MID_LIFE, under all of it LATE_LIFE, then BEYOND_LIFE. UNKNOWN without a date or a life.
     */
    public static AgeBand ageBand(LocalDate since, Integer lifeMonths, LocalDate today) {
        if (since == null || lifeMonths == null || lifeMonths < 1) return AgeBand.UNKNOWN;
        long months = java.time.temporal.ChronoUnit.MONTHS.between(since, today);
        if (months * 4 < lifeMonths) return AgeBand.NEW;
        if (months * 4 < lifeMonths * 3L) return AgeBand.MID_LIFE;
        if (months < lifeMonths) return AgeBand.LATE_LIFE;
        return AgeBand.BEYOND_LIFE;
    }

    /** 400 {@code USEFUL_LIFE_INVALID} outside 1 to 1200 months; null stays null. */
    public static Integer usefulLife(Integer months) {
        if (months == null) return null;
        if (months < 1 || months > 1200) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A useful life is from 1 to 1200 months.", "USEFUL_LIFE_INVALID");
        }
        return months;
    }

    /** The next event number of an asset with {@code last} events. */
    public static int nextSeq(Integer last) {
        return last == null ? 1 : last + 1;
    }
}
