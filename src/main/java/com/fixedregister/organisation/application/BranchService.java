package com.fixedregister.organisation.application;

import com.fixedregister.access.application.AccessService;
import com.fixedregister.access.application.BranchScope;
import com.fixedregister.audit.application.AuditService;
import com.fixedregister.config.Auditor;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.factory.Pagination;
import com.fixedregister.factory.QueryBuilder;
import com.fixedregister.organisation.api.BranchDTO;
import com.fixedregister.organisation.api.MoveBranchRequest;
import com.fixedregister.organisation.domain.Branch;
import com.fixedregister.records.PagedResult;
import com.fixedregister.reference.application.ReferenceService;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.CurrentUser;
import com.fixedregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * The branch tree. Labels come from the organisation's counter (b1, b2, ...) and paths are ltree label paths, so
 * subtrees, ancestors and moves are single SQL statements. Every list is limited to the branches the membership
 * can reach.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = com.fixedregister.exception.ApiError.class)
public class BranchService {
    private final CrudService cs;
    private final AccessService access;
    private final OrgCounters counters;
    private final AuditService audit;
    private final ReferenceService reference;

    public BranchService(CrudService cs, AccessService access, OrgCounters counters, AuditService audit,
                         ReferenceService reference) {
        this.cs = cs;
        this.access = access;
        this.counters = counters;
        this.audit = audit;
        this.reference = reference;
    }

    // ---- reading

    /** The reachable branches as a tree, ordered by name within each level. */
    public List<BranchDTO> tree(boolean includeClosed) {
        QueryBuilder<Branch> qb = Branch.query(cs.getEm());
        applyScope(qb, access.scope());
        if (!includeClosed) qb.andWhere(Branch._status, Branch.Status.ACTIVE);
        List<Branch> branches = qb.orderByAsc(Branch._depth).thenByAsc(Branch._name).list();

        Map<UUID, BranchDTO> byId = new LinkedHashMap<>();
        branches.forEach(b -> {
            BranchDTO dto = toDto(b);
            dto.setChildren(new ArrayList<>());
            byId.put(b.getId(), dto);
        });
        List<BranchDTO> roots = new ArrayList<>();
        for (BranchDTO dto : byId.values()) {
            BranchDTO parent = dto.getParentId() == null ? null : byId.get(dto.getParentId());
            if (parent == null) roots.add(dto); else parent.getChildren().add(dto);
        }
        return roots;
    }

    /** A page of reachable branches, optionally filtered by name or code and status. */
    public PagedResult<BranchDTO> list(Pageable pageable, String search, Branch.Status status) {
        BranchScope scope = access.scope();
        Pagination<Branch> pagination = new Pagination<>(Branch.class, cs);
        PagedResult<Branch> page = pagination.page(pageable, qb -> {
            applyScope(qb, scope);
            if (status != null) qb.andWhere(Branch._status, status);
            String q = JavaUtils.trimToNull(search);
            if (q != null) {
                // whereLikeIgnoreCase wraps the term in %...% and lowercases it
                qb.and().begin().whereLikeIgnoreCase(Branch._name, q).orWhereLikeIgnoreCase(Branch._code, q).end();
            }
            if (!pageable.getSort().isSorted()) qb.orderByAsc(Branch._name).thenByAsc(Branch._id);
        });
        return pagination.map(page, this::toDto);
    }

    public BranchDTO findById(UUID id) {
        return toDto(getReachable(id));
    }

    /** The branch and its ancestors from the root, for breadcrumbs. */
    public List<BranchDTO> ancestors(UUID id) {
        Branch branch = getReachable(id);
        return Branch.query(cs.getEm())
                .nativeQuery("SELECT * FROM branch WHERE organisation_id = :org AND path @> CAST(:path AS ltree) ORDER BY depth")
                .param("org", branch.getOrganisationId())
                .param("path", branch.getPath())
                .list().stream().map(this::toDto).toList();
    }

    // ---- changing

    @Transactional
    public BranchDTO create(BranchDTO dto) {
        UUID org = CurrentUser.organisationId();
        lockTree(org);
        if (JavaUtils.trimToNull(dto.getName()) == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the branch name.", "NAME_REQUIRED");
        }
        if (dto.getType() == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch type.", "TYPE_REQUIRED");
        }
        Branch parent = null;
        if (dto.getParentId() != null) {
            parent = getReachable(dto.getParentId());
            if (!parent.isActive()) {
                throw new ApiError(HttpStatus.CONFLICT, "A closed branch cannot get new sub-branches.", "BRANCH_CLOSED");
            }
            if (parent.getDepth() + 1 > Branch.MAX_DEPTH) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Branches can be at most " + Branch.MAX_DEPTH + " levels deep.", "BRANCH_TOO_DEEP");
            }
        } else if (!access.scope().all()) {
            // a membership limited to some branches can only add inside them
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the parent branch.", "PARENT_REQUIRED");
        }
        Branch branch = new Branch();
        JavaUtils.copyNonNull(dto, branch, BranchDTO.READ_ONLY);
        normalise(branch);
        checkReferences(branch, null);
        branch.setOrganisationId(org);
        branch.setParentId(parent == null ? null : parent.getId());
        placeInTree(branch, parent);
        cs.save(branch);
        return toDto(branch);
    }

    /** The Head office of a new organisation (at sign-up), named after it: the root of its tree. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY,
            noRollbackFor = com.fixedregister.exception.ApiError.class)
    public Branch createHeadOffice(UUID organisationId, String name, String regionCode) {
        Branch head = new Branch();
        head.setOrganisationId(organisationId);
        head.setName(name);
        head.setType(Branch.Type.HEAD_OFFICE);
        head.setRegionCode(regionCode);
        placeInTree(head, null);
        cs.save(head);
        return head;
    }

    /** Places a new branch under {@code parent} (or as a root): its label, path and depth. */
    public void placeInTree(Branch branch, Branch parent) {
        String label = "b" + counters.next(branch.getOrganisationId(), OrgCounters.BRANCH_LABEL);
        branch.setLabel(label);
        branch.setPath(parent == null ? label : parent.getPath() + "." + label);
        branch.setDepth(parent == null ? 1 : parent.getDepth() + 1);
    }

    @Transactional
    public BranchDTO update(UUID id, BranchDTO dto) {
        Branch branch = getReachable(id);
        checkVersion(branch, dto.getVersion());
        if (!branch.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "A closed branch is read only. Reopen it first.", "BRANCH_CLOSED");
        }
        if (dto.getName() != null && dto.getName().isBlank()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the branch name.", "NAME_REQUIRED");
        }
        JavaUtils.copyNonNull(dto, branch, BranchDTO.READ_ONLY);
        // an empty code clears it
        if (dto.getCode() != null && dto.getCode().isBlank()) branch.setCode(null);
        normalise(branch);
        checkReferences(branch, branch.getId());
        cs.save(branch);
        cs.flush();
        return toDto(branch);
    }

    /**
     * Re-parents a branch with its whole subtree in one statement. Refused when the new parent is inside the moving
     * subtree ({@code BRANCH_CYCLE}) or the deepest branch would go past level 5 ({@code BRANCH_TOO_DEEP}).
     */
    @Transactional
    public BranchDTO move(UUID id, MoveBranchRequest request) {
        lockTree(CurrentUser.organisationId());
        Branch moving = getReachable(id);
        checkVersion(moving, request.version());
        if (Objects.equals(moving.getParentId(), request.newParentId())) return toDto(moving);

        Branch newParent = null;
        if (request.newParentId() != null) {
            newParent = getReachable(request.newParentId());
            if (isInSubtree(newParent.getPath(), moving.getPath())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A branch cannot be moved under itself or one of its sub-branches.", "BRANCH_CYCLE");
            }
            if (!newParent.isActive()) {
                throw new ApiError(HttpStatus.CONFLICT, "A closed branch cannot get new sub-branches.", "BRANCH_CLOSED");
            }
        } else if (!access.scope().all()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the new parent branch.", "PARENT_REQUIRED");
        }

        Integer deepest = cs.sql("SELECT max(depth) FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)")
                .param("org", moving.getOrganisationId())
                .param("path", moving.getPath())
                .scalar(Integer.class);
        int newDepth = newParent == null ? 1 : newParent.getDepth() + 1;
        if (newDepthOfDeepest(deepest == null ? moving.getDepth() : deepest, moving.getDepth(), newDepth) > Branch.MAX_DEPTH) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Branches can be at most " + Branch.MAX_DEPTH + " levels deep.", "BRANCH_TOO_DEEP");
        }

        UUID oldParent = moving.getParentId();
        String oldPath = moving.getPath();
        String newPrefix = newParent == null ? "" : newParent.getPath();
        cs.flush();
        // members whose home branch now sits under one of their extra branches; any of them the move takes out is flagged
        List<UUID> homeInScopeBefore = membersWithHomeUnderExtra(moving.getOrganisationId(), oldPath);
        // one UPDATE for the whole subtree: new prefix || the part of each path from the moving branch down
        cs.sql("""
                        UPDATE branch
                        SET path = CASE WHEN :prefix = '' THEN subpath(path, nlevel(CAST(:oldPath AS ltree)) - 1)
                                        ELSE CAST(:prefix AS ltree) || subpath(path, nlevel(CAST(:oldPath AS ltree)) - 1) END,
                            depth = depth - nlevel(CAST(:oldPath AS ltree)) + :newDepth,
                            parent_id = CASE WHEN id = :id THEN CAST(:newParent AS uuid) ELSE parent_id END,
                            version = version + 1,
                            updated_at = now(),
                            updated_by = :by
                        WHERE organisation_id = :org AND path <@ CAST(:oldPath AS ltree)""")
                .param("prefix", newPrefix)
                .param("oldPath", oldPath)
                .param("newDepth", newDepth)
                .param("id", moving.getId())
                .param("newParent", newParent == null ? null : newParent.getId().toString())
                .param("by", Auditor.current())
                .param("org", moving.getOrganisationId())
                .update();
        cs.getEm().clear();
        List<UUID> flagged = flagMovedOutOfScope(moving.getOrganisationId(), homeInScopeBefore);

        Branch moved = cs.getById(Branch.class, id);
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("parentId", Arrays.asList(oldParent == null ? null : oldParent.toString(),
                moved.getParentId() == null ? null : moved.getParentId().toString()));
        changes.put("path", List.of(oldPath, moved.getPath()));
        changes.put("membersNeedingHomeBranch", flagged.size());
        audit.record(moved.getOrganisationId(), CurrentUser.id(), "BRANCH_MOVED", "branch", moved.getId(), changes);
        for (UUID membershipId : flagged) {
            audit.record(moved.getOrganisationId(), CurrentUser.id(), "HOME_BRANCH_OUT_OF_SCOPE", "membership", membershipId,
                    Map.of("branchMoved", moved.getId().toString()));
        }
        return toDto(moved);
    }

    /**
     * SELECTED-scope members whose home branch is in the moved subtree at {@code movedPath} and lies strictly under one
     * of their extra branches (only they can lose that; an extra above the home moves together with it). Their rows
     * are locked, so an Admin's edit of the same member waits for the move instead of being overwritten by the flag.
     * Native: ltree. Members out of the mover's reach are flagged too (and counted in the move's audit entry).
     */
    private List<UUID> membersWithHomeUnderExtra(UUID organisationId, String movedPath) {
        return cs.sql("""
                        SELECT m.id FROM membership m JOIN branch h ON h.id = m.home_branch_id
                        WHERE m.organisation_id = :org AND m.branch_scope = 'SELECTED' AND m.status <> 'REMOVED'
                          AND h.path <@ CAST(:moved AS ltree)
                          AND EXISTS (SELECT 1 FROM membership_branch mb JOIN branch e ON e.id = mb.branch_id
                                      WHERE mb.membership_id = m.id AND e.id <> h.id AND h.path <@ e.path)
                        FOR UPDATE OF m""")
                .param("org", organisationId)
                .param("moved", movedPath)
                .rows().stream().map(r -> (UUID) r.get("id")).toList();
    }

    /** Of {@code candidates}, flags (and returns) those whose home branch no longer lies under any of their extra branches. */
    private List<UUID> flagMovedOutOfScope(UUID organisationId, List<UUID> candidates) {
        if (candidates.isEmpty()) return List.of();
        return cs.sql("""
                        UPDATE membership m SET home_review = 'MOVED_OUT_OF_SCOPE', home_review_at = now(),
                                                version = m.version + 1, updated_at = now(), updated_by = :by
                        FROM branch h
                        WHERE h.id = m.home_branch_id AND m.organisation_id = :org AND m.id = ANY(CAST(:ids AS uuid[]))
                          AND NOT EXISTS (SELECT 1 FROM membership_branch mb JOIN branch e ON e.id = mb.branch_id
                                          WHERE mb.membership_id = m.id AND e.id <> h.id AND h.path <@ e.path)
                        RETURNING m.id""")
                .param("org", organisationId)
                .param("ids", "{" + String.join(",", candidates.stream().map(UUID::toString).toList()) + "}")
                .param("by", Auditor.current())
                .rows().stream().map(r -> (UUID) r.get("id")).toList();
    }

    /** The new depth of the deepest branch of a subtree whose top moves from {@code oldTop} to {@code newTop}. */
    static int newDepthOfDeepest(int deepest, int oldTop, int newTop) {
        return deepest - oldTop + newTop;
    }

    /** Whether {@code path} equals {@code root} or lies below it (ltree {@code path <@ root}). */
    static boolean isInSubtree(String path, String root) {
        return path.equals(root) || path.startsWith(root + ".");
    }

    /**
     * Closes a branch that has no active sub-branches. The organisation's last active branch cannot be closed.
     * A closed branch is read only and can be reopened.
     */
    @Transactional
    public BranchDTO close(UUID id, Long version) {
        lockTree(CurrentUser.organisationId());
        Branch branch = getReachable(id);
        checkVersion(branch, version);
        if (!branch.isActive()) return toDto(branch);
        long activeChildren = Branch.query(cs.getEm())
                .where(Branch._parentId, id)
                .andWhere(Branch._status, Branch.Status.ACTIVE)
                .count();
        if (activeChildren > 0) {
            throw new ApiError(HttpStatus.CONFLICT, "Close or move its sub-branches first.", "BRANCH_HAS_ACTIVE_CHILDREN");
        }
        long active = Branch.query(cs.getEm()).where(Branch._status, Branch.Status.ACTIVE).count();
        if (active <= 1) {
            throw new ApiError(HttpStatus.CONFLICT, "The organisation's last active branch cannot be closed.", "LAST_ACTIVE_BRANCH");
        }
        branch.setStatus(Branch.Status.CLOSED);
        branch.setClosedAt(AppTime.now());
        cs.save(branch);
        cs.flush();
        return toDto(branch);
    }

    @Transactional
    public BranchDTO reopen(UUID id, Long version) {
        lockTree(CurrentUser.organisationId());
        Branch branch = getReachable(id);
        checkVersion(branch, version);
        if (branch.isActive()) return toDto(branch);
        if (branch.getParentId() != null && !cs.getById(Branch.class, branch.getParentId()).isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "Reopen the parent branch first.", "PARENT_CLOSED");
        }
        branch.setStatus(Branch.Status.ACTIVE);
        branch.setClosedAt(null);
        cs.save(branch);
        cs.flush();
        return toDto(branch);
    }

    // ---- helpers

    /**
     * Serialises changes to one organisation's tree: create, move, close and reopen each read paths and statuses of
     * other branches (cycle, depth, active children, last active branch), so two of them at once could otherwise both
     * pass their checks on stale rows (e.g. "move A under B" and "move B under A"). Locks the organisation row until
     * the transaction ends; callers read the branches they need only after this.
     */
    private void lockTree(UUID organisationId) {
        cs.sql("SELECT 1 FROM organisation WHERE id = :org FOR UPDATE")
                .param("org", organisationId)
                .scalar(Integer.class);
    }

    /** The branch, if it exists in the organisation and the membership can reach it; 404 otherwise. */
    public Branch getReachable(UUID id) {
        Branch branch = cs.getById(Branch.class, id);
        access.requireReachable(branch);
        return branch;
    }

    /** Limits a branch query to the scope's subtrees (resolved to ids: JPQL has no ltree operators). */
    private void applyScope(QueryBuilder<Branch> qb, BranchScope scope) {
        if (scope.all()) {
            qb.where(Branch._organisationId, CurrentUser.organisationId());
            return;
        }
        List<UUID> ids = reachableIds(scope);
        qb.whereIn(Branch._id, ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
    }

    /**
     * The ids of the branches a scope limited to some subtrees reaches (closed ones too); for other modules that
     * limit their lists to reachable branches. Call it only when {@code scope.all()} is false.
     */
    public List<UUID> reachableIds(BranchScope scope) {
        if (scope.all()) throw new IllegalStateException("an unlimited scope reaches every branch: filter by organisation");
        return scope.paths().isEmpty() ? List.of() : cs.sql(
                        "SELECT id FROM branch WHERE organisation_id = :org AND path <@ ANY(CAST(:paths AS ltree[]))")
                .param("org", CurrentUser.organisationId())
                .param("paths", scope.sqlArray())
                .list(row -> (UUID) row.get(0));
    }

    private void checkReferences(Branch branch, UUID selfId) {
        if (branch.getRegionCode() != null && !reference.regionExists(branch.getRegionCode())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a valid region.", "REGION_INVALID");
        }
        if (branch.getCode() != null) {
            QueryBuilder<Branch> sameCode = Branch.query(cs.getEm())
                    .where(Branch._organisationId, CurrentUser.organisationId())
                    .andWhereIgnoreCase(Branch._code, branch.getCode());
            if (selfId != null) sameCode.andWhere(Branch._id, "<>", selfId);
            if (sameCode.count() > 0) {
                throw new ApiError(HttpStatus.CONFLICT, "Another branch already uses the code " + branch.getCode() + ".", "BRANCH_CODE_TAKEN");
            }
        }
    }

    private static void normalise(Branch branch) {
        if (branch.getName() != null) branch.setName(branch.getName().trim());
        branch.setCode(JavaUtils.trimToNull(branch.getCode()));
        if (branch.getRegionCode() != null) branch.setRegionCode(branch.getRegionCode().trim().toUpperCase(Locale.ROOT));
    }

    static void checkVersion(Branch branch, Long version) {
        if (version != null && version != branch.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This branch was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
    }

    public BranchDTO toDto(Branch branch) {
        return JavaUtils.copyNonNull(branch, new BranchDTO());
    }
}
