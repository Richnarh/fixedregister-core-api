package com.pointregister.maintenance.application;

import com.pointregister.approval.application.ApprovalSubjects;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.*;

/** A work order concerns its asset's branch and sector. */
@Component
class WorkOrderApprovalSubjects implements ApprovalSubjects {
    private final CrudService cs;

    WorkOrderApprovalSubjects(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public ApprovalRule.Subject subject() {
        return ApprovalRule.Subject.WORK_ORDER;
    }

    @Override
    public Map<UUID, Set<UUID>> branchesOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT id, branch_id FROM work_order WHERE id IN (:ids)")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new UUID[]{(UUID) r.get(0), (UUID) r.get(1)})
                .forEach(r -> out.computeIfAbsent(r[0], k -> new HashSet<>()).add(r[1]));
        return out;
    }

    @Override
    public Map<UUID, Set<String>> sectorsOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<String>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT id, sector_code FROM work_order WHERE id IN (:ids)")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new Object[]{r.get(0), r.get(1)})
                .forEach(r -> out.computeIfAbsent((UUID) r[0], k -> new HashSet<>()).add((String) r[1]));
        return out;
    }
}
