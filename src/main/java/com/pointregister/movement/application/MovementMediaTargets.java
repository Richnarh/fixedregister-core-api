package com.pointregister.movement.application;

import com.pointregister.media.application.MediaTargets;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** Files on a movement are seen exactly by those who see the movement. */
@Component
class MovementMediaTargets implements MediaTargets {
    private final MovementService movements;

    MovementMediaTargets(MovementService movements) {
        this.movements = movements;
    }

    @Override
    public Set<String> types() {
        return Set.of(MovementDocuments.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        return MovementDocuments.MEDIA_TARGET.equals(targetType) && movements.canSee(targetId);
    }
}
