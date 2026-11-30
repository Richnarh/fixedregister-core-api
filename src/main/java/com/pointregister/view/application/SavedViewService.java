package com.pointregister.view.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetFilter;
import com.pointregister.asset.application.AssetSearch;
import com.pointregister.asset.application.AssetService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.view.domain.SavedView;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Saved views of the asset list. A view is its owner's: only they change or remove it, apart from removing a
 * shared view, which an Owner or Admin may also do (SECTOR_MANAGE) when a colleague leaves one behind. Shared views
 * are listed for everyone in the organisation; private ones for their owner only, and anyone else gets 404.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class SavedViewService {
    static final int MAX_VIEWS_PER_OWNER = 50;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record ViewInput(String name, Boolean shared, AssetFilter filter, List<String> columns, String sort,
                            Boolean descending, Long version) {
    }

    public record ViewDetail(UUID id, String name, boolean shared, boolean mine, UUID ownerMembershipId, AssetFilter filter,
                             List<String> columns, String sort, boolean descending, long version, OffsetDateTime createdAt,
                             OffsetDateTime updatedAt) {
    }

    private final CrudService cs;
    private final AccessService access;
    private final AssetSearch search;

    public SavedViewService(CrudService cs, AccessService access, AssetSearch search) {
        this.cs = cs;
        this.access = access;
        this.search = search;
    }

    /** Your views and the organisation's shared ones, yours first, each group by name. */
    public List<ViewDetail> list() {
        UUID me = CurrentUser.membershipId();
        return SavedView.query(cs.getEm())
                .where(SavedView._organisationId, CurrentUser.organisationId())
                .andWhereIsNull(SavedView._deletedAt)
                .and().begin().where(SavedView._ownerMembershipId, me).orWhere(SavedView._shared, true).end()
                .list().stream()
                .sorted(Comparator.comparing((SavedView v) -> !v.getOwnerMembershipId().equals(me))
                        .thenComparing(v -> v.getName().toLowerCase(Locale.ROOT)))
                .map(this::detail).toList();
    }

    public ViewDetail get(UUID id) {
        return detail(visible(id));
    }

    /** A page of what the view finds, with the runner's own reach. */
    public PagedResult<AssetService.AssetView> run(UUID id, Pageable pageable) {
        SavedView v = visible(id);
        AssetFilter filter = readFilter(v);
        if (filter == null) {
            throw new ApiError(HttpStatus.CONFLICT, "This view's filter can no longer be read. Edit the view and save it again.",
                    "VIEW_FILTER_UNREADABLE");
        }
        return search.searchWithin(filter, pageable, v.getSort(), v.isDescending());
    }

    @Transactional
    public ViewDetail create(ViewInput in) {
        UUID me = requireMember();
        String name = SavedViewRules.name(in.name());
        AssetFilter filter = in.filter() == null ? AssetFilter.none() : in.filter();
        List<String> columns = SavedViewRules.columns(in.columns());
        String sort = in.sort() == null || in.sort().isBlank() ? null : in.sort().strip();
        search.check(filter, sort);
        long mine = SavedView.query(cs.getEm()).where(SavedView._ownerMembershipId, me).andWhereIsNull(SavedView._deletedAt).count();
        if (mine >= MAX_VIEWS_PER_OWNER) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "You can keep at most " + MAX_VIEWS_PER_OWNER + " views.", "TOO_MANY_VIEWS");
        }
        requireNameFree(me, name, null);
        SavedView v = new SavedView();
        v.setOrganisationId(CurrentUser.organisationId());
        v.setOwnerMembershipId(me);
        v.setName(name);
        v.setShared(Boolean.TRUE.equals(in.shared()));
        v.setFilters(JSON.writeValueAsString(filter));
        v.setColumns(JSON.writeValueAsString(columns));
        v.setSort(sort);
        v.setDescending(Boolean.TRUE.equals(in.descending()));
        save(v);
        return detail(v);
    }

    /** Changes what is sent (name, shared, filter, columns, sort); only the owner, with the version read. */
    @Transactional
    public ViewDetail update(UUID id, ViewInput in) {
        requireMember();
        SavedView v = visible(id);
        requireOwner(v);
        SavedViewRules.checkVersion(v.getVersion(), in.version());
        // everything is checked before the view changes
        String name = in.name() == null ? v.getName() : SavedViewRules.name(in.name());
        if (!name.equalsIgnoreCase(v.getName())) requireNameFree(v.getOwnerMembershipId(), name, v.getId());
        AssetFilter stored = readFilter(v);
        AssetFilter filter = in.filter() != null ? in.filter() : stored == null ? AssetFilter.none() : stored;
        String sort = in.sort() != null ? (in.sort().isBlank() ? null : in.sort().strip()) : v.getSort();
        if (in.filter() != null || in.sort() != null) search.check(filter, sort);
        List<String> columns = in.columns() == null ? null : SavedViewRules.columns(in.columns());

        v.setName(name);
        if (in.shared() != null) v.setShared(in.shared());
        if (in.filter() != null) v.setFilters(JSON.writeValueAsString(filter));
        if (columns != null) v.setColumns(JSON.writeValueAsString(columns));
        v.setSort(sort);
        if (in.descending() != null) v.setDescending(in.descending());
        save(v);
        return detail(v);
    }

    /** Removes a view: its owner, or an Owner or Admin for a shared one. */
    @Transactional
    public void delete(UUID id, Long version) {
        requireMember();
        SavedView v = visible(id);
        boolean owner = v.getOwnerMembershipId().equals(CurrentUser.membershipId());
        if (!owner && !(v.isShared() && access.can("SECTOR_MANAGE"))) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Only the view's owner can remove it.", "FORBIDDEN");
        }
        SavedViewRules.checkVersion(v.getVersion(), version);
        v.setDeletedAt(AppTime.now());
        cs.save(v);
        cs.flush();
    }

    // ---- helpers

    /** A view belongs to a member: a support session reads shared views but cannot keep any. */
    private static UUID requireMember() {
        UUID me = CurrentUser.membershipId();
        if (me == null) throw new ApiError(HttpStatus.FORBIDDEN, "Not available in a support session.", "NOT_IN_SUPPORT_SESSION");
        return me;
    }

    /** Saves and flushes; two saves of the same name at once lose to the unique index, answered as a taken name. */
    private void save(SavedView v) {
        try {
            cs.save(v);
            cs.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException | jakarta.persistence.PersistenceException e) {
            throw new ApiError(HttpStatus.CONFLICT, "You already have a view called " + v.getName() + ".", "VIEW_NAME_TAKEN");
        }
    }

    /** Yours, or shared; 404 otherwise (another member's private view does not exist for you). */
    private SavedView visible(UUID id) {
        SavedView v = id == null ? null : cs.findById(SavedView.class, id).orElse(null);
        if (v == null || v.getDeletedAt() != null || (!v.isShared() && !v.getOwnerMembershipId().equals(CurrentUser.membershipId()))) {
            throw new ApiError(HttpStatus.NOT_FOUND, "View not found with id: " + id, "VIEW_NOT_FOUND");
        }
        return v;
    }

    private static void requireOwner(SavedView v) {
        if (!v.getOwnerMembershipId().equals(CurrentUser.membershipId())) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Only the view's owner can change it. Save a copy instead.", "FORBIDDEN");
        }
    }

    private void requireNameFree(UUID owner, String name, UUID self) {
        boolean taken = SavedView.query(cs.getEm()).where(SavedView._ownerMembershipId, owner).andWhereIsNull(SavedView._deletedAt)
                .list().stream().anyMatch(v -> !v.getId().equals(self) && v.getName().strip().equalsIgnoreCase(name));
        if (taken) throw new ApiError(HttpStatus.CONFLICT, "You already have a view called " + name + ".", "VIEW_NAME_TAKEN");
    }

    /** The stored filter; null when it can no longer be read (a value renamed since), never "match everything". */
    private static AssetFilter readFilter(SavedView v) {
        try {
            return JSON.readValue(v.getFilters(), AssetFilter.class);
        } catch (JacksonException e) {
            return null;
        }
    }

    private static List<String> columns(SavedView v) {
        try {
            return List.of(JSON.readValue(v.getColumns(), String[].class));
        } catch (JacksonException e) {
            return List.of();
        }
    }

    private ViewDetail detail(SavedView v) {
        return new ViewDetail(v.getId(), v.getName(), v.isShared(), v.getOwnerMembershipId().equals(CurrentUser.membershipId()),
                v.getOwnerMembershipId(), readFilter(v), columns(v), v.getSort(), v.isDescending(), v.getVersion(),
                v.getCreatedAt(), v.getUpdatedAt());
    }
}
