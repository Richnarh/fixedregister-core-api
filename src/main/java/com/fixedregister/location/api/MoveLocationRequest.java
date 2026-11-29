package com.fixedregister.location.api;

import java.util.UUID;

/** Re-parents a location within its branch: {@code newParentId} null makes it a top location of the branch. */
public record MoveLocationRequest(UUID newParentId, Long version) {
}
