package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * The documents of a service contract are seen by those who see the contract. The contract service is looked up when
 * asked (it uses the media service, which collects these targets).
 */
@Component
class ServiceContractMediaTargets implements MediaTargets {
    private final ObjectProvider<ServiceContractService> contracts;

    ServiceContractMediaTargets(ObjectProvider<ServiceContractService> contracts) {
        this.contracts = contracts;
    }

    @Override
    public Set<String> types() {
        return Set.of(ServiceContractService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (!ServiceContractService.MEDIA_TARGET.equals(targetType)) return false;
        try {
            contracts.getObject().contract(targetId);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }
}
