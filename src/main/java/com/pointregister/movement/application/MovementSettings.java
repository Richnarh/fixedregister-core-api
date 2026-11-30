package com.pointregister.movement.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.movement.domain.MovementRouteSetting;
import com.pointregister.movement.domain.MovementRules;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Expected days in transit: the organisation's default and, optionally, one per route (from branch to branch; the
 * same branch for moves within it). A dispatch with no expected date gets the dispatch date plus these days.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MovementSettings {
    public static final int MAX_DAYS = 365;

    public record Route(UUID fromBranchId, String fromBranchName, UUID toBranchId, String toBranchName, int days) {
    }

    /** {@code defaultDays}: the organisation's, or {@value MovementRules#DEFAULT_EXPECTED_DAYS} when it has set none. */
    public record RouteSettings(int defaultDays, boolean defaultSet, List<Route> routes) {
    }

    /** No branches: the default. Both: one route. {@code days} null removes the setting. */
    public record RouteInput(UUID fromBranchId, UUID toBranchId, Integer days) {
    }

    private final CrudService cs;

    public MovementSettings(CrudService cs) {
        this.cs = cs;
    }

    public RouteSettings routes() {
        List<MovementRouteSetting> all = MovementRouteSetting.query(cs.getEm())
                .where(MovementRouteSetting._organisationId, CurrentUser.organisationId())
                .andWhereIsNull(MovementRouteSetting._deletedAt)
                .list();
        Optional<MovementRouteSetting> def = all.stream().filter(r -> r.getFromBranchId() == null).findFirst();
        Set<UUID> ids = new HashSet<>();
        all.stream().filter(r -> r.getFromBranchId() != null).forEach(r -> {
            ids.add(r.getFromBranchId());
            ids.add(r.getToBranchId());
        });
        Map<UUID, String> names = new HashMap<>();
        if (!ids.isEmpty()) Branch.query(cs.getEm()).whereIn(Branch._id, ids).list().forEach(b -> names.put(b.getId(), b.getName()));
        List<Route> routes = all.stream().filter(r -> r.getFromBranchId() != null)
                .map(r -> new Route(r.getFromBranchId(), names.get(r.getFromBranchId()), r.getToBranchId(),
                        names.get(r.getToBranchId()), r.getExpectedDays()))
                .sorted(Comparator.comparing((Route r) -> Objects.requireNonNullElse(r.fromBranchName(), ""))
                        .thenComparing(r -> Objects.requireNonNullElse(r.toBranchName(), "")))
                .toList();
        return new RouteSettings(def.map(MovementRouteSetting::getExpectedDays).orElse(MovementRules.DEFAULT_EXPECTED_DAYS),
                def.isPresent(), routes);
    }

    @Transactional
    public RouteSettings set(RouteInput in) {
        if ((in.fromBranchId() == null) != (in.toBranchId() == null)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose both branches of the route, or neither for the default.", "ROUTE_INVALID");
        }
        if (in.days() != null && (in.days() < 1 || in.days() > MAX_DAYS)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Expected days are 1 to " + MAX_DAYS + ".", "DAYS_INVALID");
        }
        if (in.fromBranchId() != null) {
            requireBranch(in.fromBranchId());
            requireBranch(in.toBranchId());
        }
        var qb = MovementRouteSetting.query(cs.getEm()).where(MovementRouteSetting._organisationId, CurrentUser.organisationId());
        if (in.fromBranchId() == null) qb.andWhereIsNull(MovementRouteSetting._fromBranchId);
        else qb.andWhere(MovementRouteSetting._fromBranchId, in.fromBranchId()).andWhere(MovementRouteSetting._toBranchId, in.toBranchId());
        Optional<MovementRouteSetting> existing = qb.list().stream().findFirst();
        if (in.days() == null) {
            existing.ifPresent(cs::delete);
        } else {
            MovementRouteSetting r = existing.orElseGet(() -> {
                MovementRouteSetting n = new MovementRouteSetting();
                n.setOrganisationId(CurrentUser.organisationId());
                n.setFromBranchId(in.fromBranchId());
                n.setToBranchId(in.toBranchId());
                return n;
            });
            r.setExpectedDays(in.days());
            cs.save(r);
        }
        cs.flush();
        return routes();
    }

    private void requireBranch(UUID id) {
        cs.findById(Branch.class, id).filter(b -> b.getDeletedAt() == null)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Branch not found with id: " + id, "BRANCH_NOT_FOUND"));
    }
}
