package com.pointregister.maintenance.application;

import com.pointregister.maintenance.domain.WorkOrder;

import java.util.Map;

/**
 * Told of every step a work order's timeline records (CREATED, FROM_PLAN, SUBMITTED_FOR_APPROVAL, APPROVAL_STEP,
 * APPROVED, REJECTED, ASSIGNED, STARTED, ON_HOLD, RESUMED, EXTRA_COST_APPROVAL, COMPLETED, REOPENED, CLOSED, CANCELLED,
 * OUT_OF_SERVICE, BACK_IN_SERVICE, ...), in the writer's transaction: the notifications listen here. A listener must
 * not throw for a notification it cannot send.
 */
public interface WorkOrderListener {

    void onStep(WorkOrder workOrder, String step, Map<String, ?> data);
}
