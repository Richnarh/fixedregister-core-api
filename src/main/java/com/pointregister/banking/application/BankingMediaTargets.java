package com.pointregister.banking.application;

import com.pointregister.media.application.MediaTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** A data wipe's evidence is seen by whoever can see the wipe (its device in reach). */
@Component
class BankingMediaTargets implements MediaTargets {
    private final ObjectProvider<BankingService> service;

    BankingMediaTargets(ObjectProvider<BankingService> service) {
        this.service = service;
    }

    @Override
    public Set<String> types() {
        return Set.of(BankingService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        return service.getObject().canSeeWipe(targetId);
    }
}
