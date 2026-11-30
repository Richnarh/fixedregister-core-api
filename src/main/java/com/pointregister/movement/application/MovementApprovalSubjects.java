package com.pointregister.movement.application;

import com.pointregister.approval.application.ApprovalSubjects;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.*;

/** A movement concerns its origin and, when it has one, its destination branch. */
@Component
class MovementApprovalSubjects implements ApprovalSubjects {
    private final CrudService cs;

    MovementApprovalSubjects(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public ApprovalRule.Subject subject() {
        return ApprovalRule.Subject.MOVEMENT;
    }

    @Override
    public Map<UUID, Set<UUID>> branchesOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT id, from_branch_id, to_branch_id FROM movement WHERE id IN (:ids)")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new UUID[]{(UUID) r.get(0), (UUID) r.get(1), (UUID) r.get(2)})
                .forEach(r -> {
                    Set<UUID> b = out.computeIfAbsent(r[0], k -> new HashSet<>());
                    b.add(r[1]);
                    if (r[2] != null) b.add(r[2]);
                });
        return out;
    }

    @Override
    public Map<UUID, Set<String>> sectorsOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<String>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT DISTINCT i.movement_id, a.sector_code FROM movement_item i JOIN asset a ON a.id = i.asset_id"
                        + " WHERE i.movement_id IN (:ids) AND i.deleted_at IS NULL")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new Object[]{r.get(0), r.get(1)})
                .forEach(r -> out.computeIfAbsent((UUID) r[0], k -> new HashSet<>()).add((String) r[1]));
        return out;
    }
}
