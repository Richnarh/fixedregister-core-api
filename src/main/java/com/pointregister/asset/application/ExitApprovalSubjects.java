package com.pointregister.asset.application;

import com.pointregister.approval.application.ApprovalSubjects;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.*;

/** An exit concerns its asset's branch. */
@Component
class ExitApprovalSubjects implements ApprovalSubjects {
    private final CrudService cs;

    ExitApprovalSubjects(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public ApprovalRule.Subject subject() {
        return ApprovalRule.Subject.EXIT;
    }

    @Override
    public Map<UUID, Set<UUID>> branchesOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT e.id, a.branch_id FROM asset_exit e JOIN asset a ON a.id = e.asset_id WHERE e.id IN (:ids)")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new UUID[]{(UUID) r.get(0), (UUID) r.get(1)})
                .forEach(r -> out.computeIfAbsent(r[0], k -> new HashSet<>()).add(r[1]));
        return out;
    }

    @Override
    public Map<UUID, Set<String>> sectorsOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<String>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("SELECT e.id, a.sector_code FROM asset_exit e JOIN asset a ON a.id = e.asset_id WHERE e.id IN (:ids)")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new Object[]{r.get(0), r.get(1)})
                .forEach(r -> out.computeIfAbsent((UUID) r[0], k -> new HashSet<>()).add((String) r[1]));
        return out;
    }
}
