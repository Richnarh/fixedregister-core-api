package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Evidence on a work order (before and after photos, the job card, a certificate) is seen by those who see the work
 * order. The work order service is looked up when asked (it uses the media service, which collects these targets).
 */
@Component
class WorkOrderMediaTargets implements MediaTargets {
    private final ObjectProvider<WorkOrderService> workOrders;

    WorkOrderMediaTargets(ObjectProvider<WorkOrderService> workOrders) {
        this.workOrders = workOrders;
    }

    @Override
    public Set<String> types() {
        return Set.of(WorkOrderService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (!WorkOrderService.MEDIA_TARGET.equals(targetType)) return false;
        try {
            workOrders.getObject().visible(targetId);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }
}
