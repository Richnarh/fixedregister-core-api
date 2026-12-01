package com.pointregister.finance.application;

import com.pointregister.approval.application.ApprovalSubjects;
import com.pointregister.approval.domain.ApprovalRule;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.*;

/** A disposal concerns the branches and sectors of its assets. */
@Component
class DisposalApprovalSubjects implements ApprovalSubjects {
    private final CrudService cs;

    DisposalApprovalSubjects(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public ApprovalRule.Subject subject() {
        return ApprovalRule.Subject.DISPOSAL;
    }

    @Override
    public Map<UUID, Set<UUID>> branchesOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("""
                        SELECT i.disposal_id, a.branch_id FROM disposal_item i JOIN asset a ON a.id = i.asset_id
                        WHERE i.disposal_id IN (:ids) AND i.deleted_at IS NULL""")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new UUID[]{(UUID) r.get(0), (UUID) r.get(1)})
                .forEach(r -> out.computeIfAbsent(r[0], k -> new HashSet<>()).add(r[1]));
        return out;
    }

    @Override
    public Map<UUID, Set<String>> sectorsOf(Collection<UUID> subjectIds) {
        Map<UUID, Set<String>> out = new HashMap<>();
        if (subjectIds.isEmpty()) return out;
        cs.sql("""
                        SELECT i.disposal_id, a.sector_code FROM disposal_item i JOIN asset a ON a.id = i.asset_id
                        WHERE i.disposal_id IN (:ids) AND i.deleted_at IS NULL""")
                .param("ids", List.copyOf(subjectIds))
                .list(r -> new Object[]{r.get(0), r.get(1)})
                .forEach(r -> out.computeIfAbsent((UUID) r[0], k -> new HashSet<>()).add((String) r[1]));
        return out;
    }
}
