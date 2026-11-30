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
}
