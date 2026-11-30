package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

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

    /** Statuses a registration or an edit may set: every one but DISPOSED, which only the disposal workflow sets. */
    public static Asset.Status settableStatus(Asset.Status status) {
        if (status == Asset.Status.DISPOSED) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset is disposed of through the disposal workflow, not an edit.",
                    "STATUS_NOT_ALLOWED");
        }
        return status;
    }

    /** A disposed asset is read only. */
    public static void requireEditable(Asset asset) {
        if (asset.getStatus() == Asset.Status.DISPOSED) {
            throw new ApiError(HttpStatus.CONFLICT, "A disposed asset can no longer be changed.", "ASSET_DISPOSED");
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

    /** The next event number of an asset with {@code last} events. */
    public static int nextSeq(Integer last) {
        return last == null ? 1 : last + 1;
    }
}
