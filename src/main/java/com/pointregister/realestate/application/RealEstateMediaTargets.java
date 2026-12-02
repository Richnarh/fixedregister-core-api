package com.pointregister.realestate.application;

import com.pointregister.media.application.MediaTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** A vault document's file is seen by whoever can see the document (its place in reach). */
@Component
class RealEstateMediaTargets implements MediaTargets {
    private final ObjectProvider<RealEstateService> service;

    RealEstateMediaTargets(ObjectProvider<RealEstateService> service) {
        this.service = service;
    }

    @Override
    public Set<String> types() {
        return Set.of(RealEstateService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        return service.getObject().canSeeDocument(targetId);
    }
}
