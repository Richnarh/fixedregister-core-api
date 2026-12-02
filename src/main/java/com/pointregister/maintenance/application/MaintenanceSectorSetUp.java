package com.pointregister.maintenance.application;

import com.pointregister.catalogue.application.SectorSetUp;
import com.pointregister.catalogue.application.SectorTemplateFile;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.MaintenancePlan;
import com.pointregister.maintenance.domain.MaintenancePlanTask;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.utils.AppTime;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A sector template's maintenance plans: each named category gets the plan across the whole organisation (its head
 * office and every branch below), paused, so nothing is scheduled until the organisation has checked it and set it
 * going.
 */
@Component
class MaintenanceSectorSetUp implements SectorSetUp {
    private final CrudService cs;
    private final MaintenancePlanService plans;

    MaintenanceSectorSetUp(CrudService cs, MaintenancePlanService plans) {
        this.cs = cs;
        this.plans = plans;
    }

    @Override
    public void apply(UUID organisationId, String sectorCode, Extras extras, Map<String, UUID> categories, boolean upgrade) {
        if (extras.maintenancePlans().isEmpty()) return;
        UUID head = cs.sql("""
                        SELECT id FROM branch WHERE organisation_id = :org AND parent_id IS NULL AND deleted_at IS NULL
                        ORDER BY created_at LIMIT 1""")
                .param("org", organisationId).scalar(UUID.class);
        if (head == null) return;
        for (SectorTemplateFile.PlanTemplate p : extras.maintenancePlans()) {
            for (String code : p.categories()) {
                UUID category = categories.get(code);
                if (category == null) continue;
                List<MaintenancePlanService.TaskIn> tasks = new ArrayList<>();
                for (SectorTemplateFile.Task t : p.tasks()) {
                    tasks.add(new MaintenancePlanService.TaskIn(t.text(), t.unit() == null ? MaintenancePlanTask.Kind.CHECK
                            : MaintenancePlanTask.Kind.VALUE, t.unit(), false));
                }
                boolean meter = p.meter() != null;
                MaintenancePlanService.PlanView created = plans.create(new MaintenancePlanService.PlanIn(
                        p.categories().size() > 1 ? p.name() + " (" + code.toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + ")" : p.name(),
                        MaintenancePlan.PlanType.valueOf(p.type()), null, category, head,
                        meter ? null : p.months(), meter ? null : MaintenancePlan.CalendarUnit.MONTH,
                        meter ? p.meter() : null, meter ? BigDecimal.valueOf(p.interval()) : null,
                        meter ? MaintenancePlan.Rule.METER : MaintenancePlan.Rule.CALENDAR, MaintenancePlan.Basis.FLOATING,
                        AppTime.today(), 7, null, WorkOrder.Priority.valueOf(p.priority()), null, null, List.of(), List.of(),
                        "From the " + sectorCode.toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " template", tasks));
                plans.setActive(created.id(), created.version(), false);
            }
        }
    }
}
