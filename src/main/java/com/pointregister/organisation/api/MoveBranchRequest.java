package com.pointregister.organisation.api;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Re-parent a branch: {@code newParentId} null makes it a root. {@code version} is the branch version read. */
public record MoveBranchRequest(UUID newParentId, @NotNull Long version) {
}
