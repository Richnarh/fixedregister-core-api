package com.pointregister.approval.application;

import com.pointregister.approval.domain.ApprovalRule;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Where the requests of a subject are: the module that owns the subject (exits: the asset module; movements: the
 * movement module) answers, so the approvals inbox can follow the person's reach and the active branch without
 * knowing the other modules' tables.
 */
public interface ApprovalSubjects {

    /** The subject this module answers for. */
    ApprovalRule.Subject subject();

    /** The branches each of these requests concerns (an exit: its asset's branch; a movement: its origin and destination). */
    Map<UUID, Set<UUID>> branchesOf(Collection<UUID> subjectIds);

    /** The sectors of the assets each of these requests concerns. */
    Map<UUID, Set<String>> sectorsOf(Collection<UUID> subjectIds);
}
