package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * The photos and videos of a fault request are seen by those who see the request. The fault service is looked up when
 * asked (it uses the media service, which collects these targets).
 */
@Component
class FaultRequestMediaTargets implements MediaTargets {
    private final ObjectProvider<FaultRequestService> faults;

    FaultRequestMediaTargets(ObjectProvider<FaultRequestService> faults) {
        this.faults = faults;
    }

    @Override
    public Set<String> types() {
        return Set.of(FaultRequestService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (!FaultRequestService.MEDIA_TARGET.equals(targetType)) return false;
        try {
            faults.getObject().visible(targetId);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }
}
