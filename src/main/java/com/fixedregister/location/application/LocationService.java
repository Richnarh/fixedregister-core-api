package com.fixedregister.location.application;

import com.fixedregister.access.application.AccessService;
import com.fixedregister.access.application.BranchScope;
import com.fixedregister.audit.application.AuditService;
import com.fixedregister.config.Auditor;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.factory.Pagination;
import com.fixedregister.factory.QueryBuilder;
import com.fixedregister.location.api.LocationDTO;
import com.fixedregister.location.api.MoveLocationRequest;
import com.fixedregister.location.domain.Location;
import com.fixedregister.location.domain.LocationRules;
import com.fixedregister.organisation.application.BranchService;
import com.fixedregister.organisation.application.OrgCounters;
import com.fixedregister.organisation.domain.Branch;
import com.fixedregister.records.PagedResult;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.CurrentUser;
import com.fixedregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Sites, buildings, floors and rooms under branches. A location is reachable when its branch is, and anything out
 * of reach (or of another organisation) answers 404. Changes to one branch's tree are serialised on the branch row.
 * <p>
 * Other modules (the asset register) use {@link #requireReachable} and {@link #requireUnderBranch}.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class LocationService {
    /** The org_counter that numbers location labels (l1, l2, ...). */
    public static final String LOCATION_LABEL = "location_label";

    /** What another module needs to know about a location it was given. */
    public record LocationRef(UUID id, UUID branchId, String path, Location.Type type, boolean active) {
    }

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final OrgCounters counters;
    private final AuditService audit;
    /** What other modules keep in a location (the asset register); asked before closing one. */
    private final java.util.List<LocationOccupancy> occupancy;

    public LocationService(CrudService cs, AccessService access, BranchService branches, OrgCounters counters,
                           AuditService audit, java.util.List<LocationOccupancy> occupancy) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.counters = counters;
        this.audit = audit;
        this.occupancy = java.util.List.copyOf(occupancy);
    }

    // ---- for other modules

    /** The location, if it exists in the organisation and its branch is within reach; 404 otherwise. */
    public LocationRef requireReachable(UUID id) {
        Location location = getReachable(id);
        return new LocationRef(location.getId(), location.getBranchId(), location.getPath(), location.getType(),
                location.isActive());
    }

    /**
     * The location, reachable as above and belonging to {@code branchId}; 400 {@code LOCATION_BRANCH_MISMATCH} when it
     * is under another branch (e.g. an asset of one branch placed in another branch's room).
     */
    public LocationRef requireUnderBranch(UUID locationId, UUID branchId) {
        LocationRef ref = requireReachable(locationId);
        if (!ref.branchId().equals(branchId)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "That location belongs to another branch.", "LOCATION_BRANCH_MISMATCH");
        }
        return ref;
    }

    // ---- reading

    /** One branch's locations as a tree, ordered by name within each level. */
    public List<LocationDTO> tree(UUID branchId, boolean includeClosed) {
        branches.getReachable(branchId);
        QueryBuilder<Location> qb = Location.query(cs.getEm()).where(Location._branchId, branchId);
        if (!includeClosed) qb.andWhere(Location._status, Location.Status.ACTIVE);
        List<Location> locations = qb.orderByAsc(Location._depth).thenByAsc(Location._name).list();

        Map<UUID, LocationDTO> byId = new LinkedHashMap<>();
        locations.forEach(l -> {
            LocationDTO dto = toDto(l);
            dto.setChildren(new ArrayList<>());
            byId.put(l.getId(), dto);
        });
        List<LocationDTO> roots = new ArrayList<>();
        for (LocationDTO dto : byId.values()) {
            LocationDTO parent = dto.getParentId() == null ? null : byId.get(dto.getParentId());
            // a closed parent left out of the tree: its open children show at the top
            if (parent == null) roots.add(dto); else parent.getChildren().add(dto);
        }
        return roots;
    }

    /** A page of reachable locations, optionally of one branch, type and status, or matching a name or code. */
    public PagedResult<LocationDTO> list(Pageable pageable, UUID branchId, Location.Type type, Location.Status status,
                                         String search) {
        if (branchId != null) branches.getReachable(branchId);
        BranchScope scope = access.scope();
        List<UUID> reachable = scope.all() || branchId != null ? null : branches.reachableIds(scope);
        Pagination<Location> pagination = new Pagination<>(Location.class, cs);
        PagedResult<Location> page = pagination.page(pageable, qb -> {
            qb.where(Location._organisationId, CurrentUser.organisationId());
            if (branchId != null) qb.andWhere(Location._branchId, branchId);
            if (reachable != null) qb.andWhereIn(Location._branchId, reachable.isEmpty() ? List.of(new UUID(0, 0)) : reachable);
            if (type != null) qb.andWhere(Location._type, type);
            if (status != null) qb.andWhere(Location._status, status);
            String q = JavaUtils.trimToNull(search);
            if (q != null) {
                qb.and().begin().whereLikeIgnoreCase(Location._name, q).orWhereLikeIgnoreCase(Location._code, q).end();
            }
            if (!pageable.getSort().isSorted()) qb.orderByAsc(Location._name).thenByAsc(Location._id);
        });
        return pagination.map(page, this::toDto);
    }

    public LocationDTO findById(UUID id) {
        return toDto(getReachable(id));
    }

    /** The location and the locations above it, from the top of its branch (breadcrumbs). */
    public List<LocationDTO> ancestors(UUID id) {
        Location location = getReachable(id);
        return Location.query(cs.getEm())
                .nativeQuery("""
                        SELECT * FROM location
                        WHERE organisation_id = :org AND branch_id = :branch AND path @> CAST(:path AS ltree)
                        ORDER BY depth""")
                .param("org", location.getOrganisationId())
                .param("branch", location.getBranchId())
                .param("path", location.getPath())
                .list().stream().map(this::toDto).toList();
    }

    // ---- changing

    /**
     * Adds a location under {@code parentId}, or at the top of {@code branchId}. With both, the parent must be in
     * that branch. The branch and the parent must be open.
     */
    @Transactional
    public LocationDTO create(LocationDTO dto) {
        if (dto.getBranchId() == null && dto.getParentId() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch.", "BRANCH_REQUIRED");
        }
        if (JavaUtils.trimToNull(dto.getName()) == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the location's name.", "NAME_REQUIRED");
        }
        if (dto.getType() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose site, building, floor or room.", "TYPE_REQUIRED");
        }
        Location parent = dto.getParentId() == null ? null : getReachable(dto.getParentId());
        UUID branchId = parent != null ? parent.getBranchId() : dto.getBranchId();
        if (dto.getBranchId() != null && !dto.getBranchId().equals(branchId)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "That parent location belongs to another branch.", "LOCATION_BRANCH_MISMATCH");
        }
        lockBranch(branchId);
        requireOpenBranch(branchId);
        if (parent != null) {
            cs.getEm().refresh(parent);
            if (!parent.isActive()) {
                throw new ApiError(HttpStatus.CONFLICT, "A closed location cannot get new locations inside it.", "LOCATION_CLOSED");
            }
        }
        LocationRules.checkPlacement(parent == null ? null : parent.getType(), dto.getType(), List.of());

        Location location = new Location();
        JavaUtils.copyNonNull(dto, location, LocationDTO.READ_ONLY);
        normalise(location);
        LocationRules.checkGps(location.getGpsLat(), location.getGpsLng());
        checkCode(location.getCode(), null);
        UUID org = CurrentUser.organisationId();
        location.setOrganisationId(org);
        location.setBranchId(branchId);
        location.setParentId(parent == null ? null : parent.getId());
        String label = "l" + counters.next(org, LOCATION_LABEL);
        location.setLabel(label);
        location.setPath(parent == null ? label : parent.getPath() + "." + label);
        location.setDepth(parent == null ? 1 : parent.getDepth() + 1);
        cs.save(location);
        return toDto(location);
    }

    /** Edits the name, code, type, digital address, GPS and notes of an open location in an open branch. */
    @Transactional
    public LocationDTO update(UUID id, LocationDTO dto) {
        Location location = getReachable(id);
        lockBranch(location.getBranchId());
        requireOpenBranch(location.getBranchId());
        checkVersion(location, dto.getVersion());
        if (!location.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "A closed location is read only. Reopen it first.", "LOCATION_CLOSED");
        }
        // Everything is worked out and checked before the entity changes: an ApiError does not roll back, so a
        // half-applied change would otherwise be saved behind the error.
        if (dto.getName() != null && dto.getName().isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the location's name.", "NAME_REQUIRED");
        }
        Location.Type type = dto.getType() != null ? dto.getType() : location.getType();
        if (type != location.getType()) {
            Location.Type parentType = location.getParentId() == null ? null : cs.getById(Location.class, location.getParentId()).getType();
            LocationRules.checkPlacement(parentType, type, childTypes(location));
        }
        // an empty string clears code, digital address and notes
        String code = dto.getCode() == null ? location.getCode() : JavaUtils.trimToNull(dto.getCode());
        String digitalAddress = dto.getDigitalAddress() == null ? location.getDigitalAddress()
                : LocationRules.normaliseDigitalAddress(dto.getDigitalAddress());
        String notes = dto.getNotes() == null ? location.getNotes() : JavaUtils.trimToNull(dto.getNotes());
        java.math.BigDecimal lat = dto.getGpsLat() != null ? dto.getGpsLat() : location.getGpsLat();
        java.math.BigDecimal lng = dto.getGpsLng() != null ? dto.getGpsLng() : location.getGpsLng();
        if (Boolean.TRUE.equals(dto.getClearGps())) {
            if (dto.getGpsLat() != null || dto.getGpsLng() != null) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Send a new GPS position or clearGps, not both.", "GPS_INVALID");
            }
            lat = null;
            lng = null;
        }
        LocationRules.checkGps(lat, lng);
        checkCode(code, location.getId());

        if (dto.getName() != null) location.setName(dto.getName().trim());
        location.setType(type);
        location.setCode(code);
        location.setDigitalAddress(digitalAddress);
        location.setNotes(notes);
        location.setGpsLat(lat);
        location.setGpsLng(lng);
        cs.save(location);
        cs.flush();
        return toDto(location);
    }

    /**
     * Moves a location with everything inside it under another location of the same branch, or to the top of the
     * branch. Refused when the new parent is inside the moving location ({@code LOCATION_CYCLE}) or may not hold its
     * type ({@code LOCATION_TYPE_ORDER}).
     */
    @Transactional
    public LocationDTO move(UUID id, MoveLocationRequest request) {
        Location moving = getReachable(id);
        lockBranch(moving.getBranchId());
        requireOpenBranch(moving.getBranchId());
        cs.getEm().refresh(moving);
        checkVersion(moving, request.version());
        if (!moving.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "A closed location is read only. Reopen it first.", "LOCATION_CLOSED");
        }
        if (Objects.equals(moving.getParentId(), request.newParentId())) return toDto(moving);

        Location newParent = null;
        if (request.newParentId() != null) {
            newParent = getReachable(request.newParentId());
            cs.getEm().refresh(newParent);
            if (!newParent.getBranchId().equals(moving.getBranchId())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A location can only move within its branch.", "LOCATION_BRANCH_MISMATCH");
            }
            if (LocationRules.isInSubtree(newParent.getPath(), moving.getPath())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A location cannot be moved inside itself.", "LOCATION_CYCLE");
            }
            if (!newParent.isActive()) {
                throw new ApiError(HttpStatus.CONFLICT, "A closed location cannot get new locations inside it.", "LOCATION_CLOSED");
            }
            LocationRules.checkPlacement(newParent.getType(), moving.getType(), List.of());
        }

        UUID oldParent = moving.getParentId();
        String oldPath = moving.getPath();
        String prefix = newParent == null ? "" : newParent.getPath();
        int newDepth = newParent == null ? 1 : newParent.getDepth() + 1;
        cs.flush();
        // one UPDATE for the whole subtree: new prefix || the part of each path from the moving location down
        cs.sql("""
                        UPDATE location
                        SET path = CASE WHEN :prefix = '' THEN subpath(path, nlevel(CAST(:oldPath AS ltree)) - 1)
                                        ELSE CAST(:prefix AS ltree) || subpath(path, nlevel(CAST(:oldPath AS ltree)) - 1) END,
                            depth = depth - nlevel(CAST(:oldPath AS ltree)) + :newDepth,
                            parent_id = CASE WHEN id = :id THEN CAST(:newParent AS uuid) ELSE parent_id END,
                            version = version + 1, updated_at = now(), updated_by = :by
                        WHERE organisation_id = :org AND branch_id = :branch AND path <@ CAST(:oldPath AS ltree)""")
                .param("prefix", prefix)
                .param("oldPath", oldPath)
                .param("newDepth", newDepth)
                .param("id", id)
                .param("newParent", newParent == null ? null : newParent.getId().toString())
                .param("by", Auditor.current())
                .param("org", moving.getOrganisationId())
                .param("branch", moving.getBranchId())
                .update();
        cs.getEm().clear();

        Location moved = cs.getById(Location.class, id);
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("parentId", Arrays.asList(oldParent == null ? null : oldParent.toString(),
                moved.getParentId() == null ? null : moved.getParentId().toString()));
        changes.put("path", List.of(oldPath, moved.getPath()));
        audit.record(moved.getOrganisationId(), CurrentUser.id(), "LOCATION_MOVED", "location", moved.getId(), changes);
        return toDto(moved);
    }

    /** Closes a location that holds no open locations. A closed location is read only and can be reopened. */
    @Transactional
    public LocationDTO close(UUID id, Long version) {
        Location location = getReachable(id);
        lockBranch(location.getBranchId());
        requireOpenBranch(location.getBranchId());
        cs.getEm().refresh(location);
        checkVersion(location, version);
        if (!location.isActive()) return toDto(location);
        long openChildren = Location.query(cs.getEm())
                .where(Location._parentId, id)
                .andWhere(Location._status, Location.Status.ACTIVE)
                .count();
        if (openChildren > 0) {
            throw new ApiError(HttpStatus.CONFLICT, "Close or move the locations inside it first.", "LOCATION_HAS_OPEN_CHILDREN");
        }
        for (LocationOccupancy o : occupancy) {
            if (o.countIn(id) > 0) throw new ApiError(HttpStatus.CONFLICT, o.blockedMessage(), o.blockedCode());
        }
        location.setStatus(Location.Status.CLOSED);
        location.setClosedAt(AppTime.now());
        cs.save(location);
        cs.flush();
        return toDto(location);
    }

    @Transactional
    public LocationDTO reopen(UUID id, Long version) {
        Location location = getReachable(id);
        lockBranch(location.getBranchId());
        requireOpenBranch(location.getBranchId());
        cs.getEm().refresh(location);
        checkVersion(location, version);
        if (location.isActive()) return toDto(location);
        if (location.getParentId() != null && !cs.getById(Location.class, location.getParentId()).isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "Reopen the location it is in first.", "PARENT_CLOSED");
        }
        location.setStatus(Location.Status.ACTIVE);
        location.setClosedAt(null);
        cs.save(location);
        cs.flush();
        return toDto(location);
    }

    // ---- helpers

    /** The location, if it exists in the organisation and its branch is reachable; 404 otherwise. */
    private Location getReachable(UUID id) {
        Location location = id == null ? null : cs.findById(Location.class, id).orElse(null);
        if (location == null || !reachable(location.getBranchId())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Location not found with id: " + id, "LOCATION_NOT_FOUND");
        }
        return location;
    }

    private boolean reachable(UUID branchId) {
        Branch branch = cs.findById(Branch.class, branchId).orElse(null);
        return branch != null && access.scope().reaches(branch.getPath());
    }

    /** 404 for a branch out of reach, 409 {@code BRANCH_CLOSED} for a closed one: its locations are read only. */
    private void requireOpenBranch(UUID branchId) {
        Branch branch = branches.getReachable(branchId);
        if (!branch.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "The branch is closed: its locations are read only.", "BRANCH_CLOSED");
        }
    }

    /**
     * Serialises changes to one branch's location tree (create, edits, move, close, reopen read other locations'
     * paths, types and statuses). A transaction-scoped advisory lock on the branch, not a row lock: the branch row
     * stays free for branch changes and for inserts that reference it, so this cannot deadlock with them. Callers
     * re-read the locations they check after this.
     */
    private void lockBranch(UUID branchId) {
        // pg_advisory_xact_lock returns void: select a constant from it so the result maps to a plain integer
        cs.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))) AS locked")
                .param("key", "location-tree:" + branchId)
                .scalar(Integer.class);
    }

    private List<Location.Type> childTypes(Location location) {
        return Location.query(cs.getEm()).where(Location._parentId, location.getId()).list()
                .stream().map(Location::getType).distinct().toList();
    }

    private void checkCode(String code, UUID selfId) {
        if (code == null) return;
        QueryBuilder<Location> sameCode = Location.query(cs.getEm())
                .where(Location._organisationId, CurrentUser.organisationId())
                .andWhereIgnoreCase(Location._code, code);
        if (selfId != null) sameCode.andWhere(Location._id, "<>", selfId);
        if (sameCode.count() > 0) {
            throw new ApiError(HttpStatus.CONFLICT, "Another location already uses the code " + code + ".", "LOCATION_CODE_TAKEN");
        }
    }

    private static void normalise(Location location) {
        if (location.getName() != null) location.setName(location.getName().trim());
        location.setCode(JavaUtils.trimToNull(location.getCode()));
        location.setNotes(JavaUtils.trimToNull(location.getNotes()));
        location.setDigitalAddress(LocationRules.normaliseDigitalAddress(location.getDigitalAddress()));
    }

    static void checkVersion(Location location, Long version) {
        if (version != null && version != location.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This location was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
    }

    public LocationDTO toDto(Location location) {
        return JavaUtils.copyNonNull(location, new LocationDTO());
    }
}
