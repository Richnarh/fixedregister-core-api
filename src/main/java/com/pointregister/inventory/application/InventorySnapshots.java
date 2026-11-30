package com.pointregister.inventory.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.inventory.domain.InventorySnapshotRun;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Month-end snapshots of the inventory. Shortly after a month ends each active organisation's inventory is stored as
 * it is: an independent record that the "as at"
 * rebuild from the ledger must match. {@link #check} compares the two at the moment the snapshot was taken.
 * {@link InventorySnapshotJob} takes them.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class InventorySnapshots {
    /** Most differences a check lists. */
    static final int MAX_DIFFERENCES = 200;

    public record SnapshotView(UUID id, LocalDate period, OffsetDateTime takenAt, int assets) {
    }

    /** {@code changedAfterMonthEnd}: the asset changed between the month's end and the snapshot, which explains it. */
    public record Difference(UUID assetId, boolean inSnapshot, boolean inRebuild, List<String> fields, boolean changedAfterMonthEnd) {
    }

    /**
     * The rebuild "as at" the month's end ({@code monthEnd}, the first moment of the next month) against the stored
     * snapshot taken at {@code takenAt}. {@code matches}: no difference at all; {@code unexplained}: differences not
     * explained by a change after the month's end (the ones that point at a fault).
     */
    public record Check(LocalDate period, OffsetDateTime monthEnd, OffsetDateTime takenAt, int assets, boolean matches,
                        long unexplained, List<Difference> differences) {
    }

    private final CrudService cs;
    private final AccessService access;

    public InventorySnapshots(CrudService cs, AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    // ---- reading

    /** The organisation's snapshots, newest first. Whole-organisation figures: for members who reach every branch and sector. */
    public List<SnapshotView> list() {
        requireWholeOrganisation();
        return InventorySnapshotRun.query(cs.getEm())
                .where(InventorySnapshotRun._organisationId, CurrentUser.organisationId())
                .orderByDesc(InventorySnapshotRun._period)
                .list().stream().map(InventorySnapshots::view).toList();
    }

    /**
     * Rebuilds the inventory from the ledger at the moment the month's snapshot was taken and compares them asset by
     * asset. 404 {@code SNAPSHOT_NOT_FOUND} when there is none for the period.
     */
    public Check check(LocalDate period) {
        requireWholeOrganisation();
        LocalDate p = InventoryRules.monthEnd(period);
        InventorySnapshotRun run = InventorySnapshotRun.query(cs.getEm())
                .where(InventorySnapshotRun._organisationId, CurrentUser.organisationId())
                .andWhere(InventorySnapshotRun._period, p)
                .list().stream().findFirst()
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "There is no snapshot for " + p + ".", "SNAPSHOT_NOT_FOUND"));
        OffsetDateTime monthEnd = p.plusDays(1).atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
        InventorySql.Query q = InventorySql.compare(run.getOrganisationId(), run.getId(), monthEnd, run.getTakenAt(), MAX_DIFFERENCES);
        List<Difference> differences = cs.sql(q.sql()).params(q.params()).list(r -> new Difference((UUID) r.get("asset_id"),
                Boolean.TRUE.equals(r.getBoolean("in_snapshot")), Boolean.TRUE.equals(r.getBoolean("in_rebuild")),
                r.getStringList("fields"), Boolean.TRUE.equals(r.getBoolean("changed_after"))));
        long unexplained = differences.stream().filter(d -> !d.changedAfterMonthEnd()).count();
        return new Check(p, monthEnd, run.getTakenAt(), run.getAssets(), differences.isEmpty(), unexplained, differences);
    }

    /** Snapshots and their check cover the whole organisation: 403 {@code WHOLE_ORGANISATION_ONLY} for a narrower reach. */
    private void requireWholeOrganisation() {
        if (!access.scope().all() || !access.sectorScope().all()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Month-end snapshots cover the whole organisation: they are for members who "
                    + "reach every branch and sector.", "WHOLE_ORGANISATION_ONLY");
        }
    }

    private static SnapshotView view(InventorySnapshotRun r) {
        return new SnapshotView(r.getId(), r.getPeriod(), r.getTakenAt(), r.getAssets());
    }
}
