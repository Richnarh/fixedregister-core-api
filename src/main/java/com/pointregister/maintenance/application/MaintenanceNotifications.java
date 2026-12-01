package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.FaultRequest;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.notification.TextMessages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Maintenance emails (the spec's notification table; SMS, WhatsApp and in-app come with Phase 8):
 * <ul>
 *   <li>a new fault request: the branch's asset managers (WORK_ORDER_ASSIGN at its branch, for its asset's sector);</li>
 *   <li>a work order assigned, or made by a plan: its assignee (the asset managers when a plan assigned no one);</li>
 *   <li>approval needed (submitted, a level given with more to come, an extra cost): its approvers (WORK_ORDER_APPROVE
 *       at the branch);</li>
 *   <li>a service-level target about to be missed or missed, preventive work overdue: the assignee and the asset
 *       managers ({@link MaintenanceAlertJob});</li>
 *   <li>a part below its minimum: the store's managers (PARTS_MANAGE at its branch);</li>
 *   <li>a contract expiring in 60, 30 or 7 days: VENDOR_CONTRACT_MANAGE holders;</li>
 *   <li>a work order completed: whoever asked for it (its creator, the member who reported the fault), and a public
 *       reporter who left a phone number, by text message with the fault's reference.</li>
 * </ul>
 * Mail goes after the change commits; recipients are read with the organisation bound, in a transaction of their own
 * (the public page and the jobs have no signed-in person). A notice that cannot go out is logged, never an error.
 */
@Component
class MaintenanceNotifications implements WorkOrderListener {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceNotifications.class);
    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);
    static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    private final CrudService cs;
    private final AccessService access;
    private final com.pointregister.notification.application.NotificationService notices;
    private final TextMessages texts;
    private final TransactionTemplate tx;

    MaintenanceNotifications(CrudService cs, AccessService access, com.pointregister.notification.application.NotificationService notices,
                             TextMessages texts, PlatformTransactionManager tm) {
        this.cs = cs;
        this.access = access;
        this.notices = notices;
        this.texts = texts;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Who a notice is for. */
    enum Audience { ASSET_MANAGERS, APPROVERS, ASSIGNEE, REQUESTER, STORE_MANAGERS, CONTRACT_MANAGERS }

    record Notice(Audience audience, String subject, String text, String path) {
    }

    /** What the notices of a work order say, taken while it is at hand. */
    record Work(UUID id, UUID organisationId, String number, String title, WorkOrder.Type type, UUID branchId, String sectorCode,
                UUID assetId, UUID assignee, UUID createdBy, UUID faultRequestId, OffsetDateTime responseDueAt,
                OffsetDateTime completionDueAt) {
        static Work of(WorkOrder w) {
            return new Work(w.getId(), w.getOrganisationId(), w.getNumber(), w.getTitle(), w.getType(), w.getBranchId(),
                    w.getSectorCode(), w.getAssetId(), w.getAssigneeMembershipId(), w.getCreatedByMembershipId(), w.getFaultRequestId(),
                    w.getResponseDueAt(), w.getCompletionDueAt());
        }
    }

    // ---- what each step calls for (pure)

    /** The notices a work order's timeline step calls for (none for most). */
    static List<Notice> forStep(String step, Work w, Map<String, ?> data) {
        String path = "/work-orders/" + w.id();
        String what = w.number() + " " + w.title();
        return switch (step) {
            case "ASSIGNED" -> w.assignee() == null ? List.of() : List.of(new Notice(Audience.ASSIGNEE, "Assigned to you: " + w.number(),
                    "Work order " + what + " is assigned to you" + due(w) + ".", path));
            case "FROM_PLAN" -> List.of(new Notice(w.assignee() == null ? Audience.ASSET_MANAGERS : Audience.ASSIGNEE,
                    "Preventive work due: " + w.number(), "The maintenance plan created work order " + what + due(w) + ".", path));
            case "SUBMITTED_FOR_APPROVAL" -> List.of(new Notice(Audience.APPROVERS, "Approve work order " + w.number(),
                    "Work order " + what + " is waiting for your approval.", path));
            case "APPROVAL_STEP" -> List.of(new Notice(Audience.APPROVERS, "Approve work order " + w.number(),
                    "Work order " + what + " was approved at one level and waits for the next.", path));
            case "EXTRA_COST_APPROVAL" -> List.of(new Notice(Audience.APPROVERS, "Extra cost to approve: " + w.number(),
                    "The costs of work order " + what + " passed its approval" + amount(data) + ". The work is on hold until the extra"
                            + " is approved.", path));
            case "COMPLETED" -> List.of(new Notice(Audience.REQUESTER, "Completed: " + w.number(),
                    "Work order " + what + " is completed.", path));
            default -> List.of();
        };
    }

    /** The notices of a service-level alert ({@link MaintenanceAlertJob}). */
    static List<Notice> forAlert(String alert, Work w) {
        String path = "/work-orders/" + w.id();
        String what = w.number() + " " + w.title();
        return switch (alert) {
            case "RESPONSE_SOON" -> sla("Response due soon: " + w.number(), "Work order " + what + " must be started by "
                    + when(w.responseDueAt()) + ".", path, w);
            case "RESPONSE_BREACHED" -> sla("Response target missed: " + w.number(), "Work order " + what + " was not started by "
                    + when(w.responseDueAt()) + ", its response target.", path, w);
            case "COMPLETION_SOON" -> sla("Completion due soon: " + w.number(), "Work order " + what + " must be completed by "
                    + when(w.completionDueAt()) + ".", path, w);
            case "COMPLETION_BREACHED" -> sla("Completion target missed: " + w.number(), "Work order " + what + " was not completed by "
                    + when(w.completionDueAt()) + ", its completion target.", path, w);
            case "PREVENTIVE_OVERDUE" -> List.of(new Notice(Audience.ASSET_MANAGERS, "Overdue preventive work: " + w.number(),
                    "Preventive work order " + what + " is past its due date.", path));
            default -> List.of();
        };
    }

    private static List<Notice> sla(String subject, String text, String path, Work w) {
        List<Notice> out = new ArrayList<>();
        if (w.assignee() != null) out.add(new Notice(Audience.ASSIGNEE, subject, text, path));
        out.add(new Notice(Audience.ASSET_MANAGERS, subject, text, path));
        return out;
    }

    private static String due(Work w) {
        return w.completionDueAt() == null ? "" : ", to complete by " + when(w.completionDueAt());
    }

    static String when(OffsetDateTime t) {
        return t == null ? "" : WHEN.format(t.atZoneSameInstant(ZONE));
    }

    private static String amount(Map<String, ?> data) {
        Object d = data == null ? null : data.get("difference");
        return d == null ? "" : " by " + d;
    }

    // ---- hooks

    @Override
    public void onStep(WorkOrder workOrder, String step, Map<String, ?> data) {
        try {
            List<Notice> notices = forStep(step, Work.of(workOrder), data);
            if (notices.isEmpty()) return;
            Work w = Work.of(workOrder);
            boolean completed = "COMPLETED".equals(step);
            String type = typeOfStep(step);
            later(() -> {
                deliver(w, notices, type);
                if (completed) textPublicReporters(w);
            });
        } catch (RuntimeException e) {
            log.warn("Work order notice not prepared: {}", e.getClass().getSimpleName());
        }
    }

    /** A service-level alert, from the job (in its transaction). */
    void alert(WorkOrder workOrder, String alert) {
        List<Notice> notices = forAlert(alert, Work.of(workOrder));
        Work w = Work.of(workOrder);
        later(() -> deliver(w, notices, "PREVENTIVE_OVERDUE".equals(alert) ? "MAINTENANCE_PREVENTIVE" : "MAINTENANCE_SLA"));
    }

    /** The catalogue type of a work order step's notices (V53). */
    static String typeOfStep(String step) {
        return switch (step) {
            case "ASSIGNED" -> "MAINTENANCE_WO_ASSIGNED";
            case "FROM_PLAN" -> "MAINTENANCE_PREVENTIVE";
            case "COMPLETED" -> "MAINTENANCE_WO_COMPLETED";
            default -> "APPROVAL_NEEDED";
        };
    }

    /** A new fault request: the branch's asset managers. */
    void faultReported(FaultRequest f) {
        UUID org = f.getOrganisationId();
        UUID branch = f.getBranchId();
        UUID asset = f.getAssetId();
        String subject = "Fault reported: " + f.getReference();
        String text = (f.getChannel() == FaultRequest.Channel.PUBLIC_QR ? "Someone scanned the asset's QR code and reported" : "A member reported")
                + " a fault (" + (f.isUsable() ? "still usable" : "not usable") + "): \"" + shorten(f.getDescription()) + "\". Review it in the"
                + " fault requests inbox: convert it to a work order, merge it or dismiss it.";
        String path = "/maintenance/faults?id=" + f.getId();
        later(() -> send(org, () -> {
            String sector = cs.sql("SELECT sector_code FROM asset WHERE id = :id").param("id", asset).scalar(String.class);
            return access.recipients(org, "WORK_ORDER_ASSIGN", List.of(branch), sector == null ? List.of() : List.of(sector), List.of());
        }, "MAINTENANCE_FAULT_REPORTED", subject, text, path, "fault_request", f.getId(), branch));
    }

    /** A part fell below its minimum in a store: its branch's parts managers. */
    void partBelowMinimum(UUID organisationId, UUID storeBranchId, String partLabel, String storeName, String quantity, String minimum,
                          UUID partId) {
        String subject = "Below minimum: " + partLabel;
        String text = partLabel + " is down to " + quantity + " in " + storeName + " (minimum " + minimum + "). Reorder it.";
        later(() -> send(organisationId, () -> access.recipients(organisationId, "PARTS_MANAGE", List.of(storeBranchId), List.of(), List.of()),
                "MAINTENANCE_PART_LOW", subject, text, "/maintenance/parts?id=" + partId, "part", partId, storeBranchId));
    }

    /** A service contract expiring in {@code days}: those who manage contracts. */
    void contractExpiring(UUID organisationId, UUID contractId, String number, String vendor, java.time.LocalDate endDate, int days,
                          List<UUID> branchIds) {
        String subject = "Contract " + number + " expires in " + days + " days";
        String text = "The service contract " + number + " with " + vendor + " ends on "
                + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(endDate) + ". Renew it, or plan for its end.";
        later(() -> send(organisationId, () -> access.recipients(organisationId, "VENDOR_CONTRACT_MANAGE", branchIds, List.of(), List.of()),
                "MAINTENANCE_CONTRACT_EXPIRING", subject, text, "/maintenance/contracts?id=" + contractId, "service_contract", contractId, null));
    }

    // ---- sending

    /** Runs after the current transaction commits (at once outside one). */
    private void later(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }

    private void deliver(Work w, List<Notice> notices, String type) {
        for (Notice n : notices) {
            send(w.organisationId(), () -> recipients(w, n.audience()), type, n.subject(), n.text(), n.path(), "work_order", w.id(), w.branchId());
        }
    }

    /** Published through the notification service (bell, email, preferences), in a transaction of its own, the organisation bound. */
    private void send(UUID org, java.util.function.Supplier<List<AccessService.Recipient>> who, String type, String subject, String text, String path,
                      String entityType, UUID entityId, UUID branchId) {
        try {
            SystemContext.run(() -> tx.execute(s -> {
                TenantSession.bind(cs.getEm(), org, null);
                Set<UUID> members = new LinkedHashSet<>();
                for (AccessService.Recipient r : who.get()) members.add(r.membershipId());
                notices.publish(com.pointregister.notification.application.NotificationService.Event.of(type, org, members, subject, text)
                        .about(entityType, entityId, path).branch(branchId));
                return null;
            }));
        } catch (RuntimeException e) {
            log.warn("Maintenance notice not sent: {}", e.getClass().getSimpleName());
        }
    }

    private List<AccessService.Recipient> recipients(Work w, Audience audience) {
        List<String> sectors = w.sectorCode() == null ? List.of() : List.of(w.sectorCode());
        return switch (audience) {
            case ASSET_MANAGERS -> access.recipients(w.organisationId(), "WORK_ORDER_ASSIGN", List.of(w.branchId()), sectors, List.of());
            case APPROVERS -> access.recipients(w.organisationId(), "WORK_ORDER_APPROVE", List.of(w.branchId()), sectors, List.of());
            case ASSIGNEE -> w.assignee() == null ? List.of() : access.recipients(w.organisationId(), "", List.of(), List.of(), List.of(w.assignee()));
            case REQUESTER -> {
                List<UUID> who = new ArrayList<>();
                if (w.createdBy() != null) who.add(w.createdBy());
                // the members who reported its faults (the one it was made from, and those merged into it)
                who.addAll(cs.sql("SELECT reported_by_membership_id FROM fault_request WHERE work_order_id = :wo"
                                + " AND reported_by_membership_id IS NOT NULL AND deleted_at IS NULL")
                        .param("wo", w.id()).list(r -> (UUID) r.get(0)));
                yield who.isEmpty() ? List.of() : access.recipients(w.organisationId(), "", List.of(), List.of(), who);
            }
            case STORE_MANAGERS, CONTRACT_MANAGERS -> List.of();
        };
    }

    /** The public reporters of the work order's faults (its own and those merged), by text message when they left a phone number. */
    private void textPublicReporters(Work w) {
        try {
            SystemContext.run(() -> tx.execute(s -> {
                TenantSession.bind(cs.getEm(), w.organisationId(), null);
                for (FaultRequest f : FaultRequest.query(cs.getEm()).where(FaultRequest._workOrderId, w.id())
                        .andWhere(FaultRequest._channel, FaultRequest.Channel.PUBLIC_QR).andWhereIsNull(FaultRequest._deletedAt).list()) {
                    if (f.getReporterPhone() != null) {
                        texts.sendNotice(f.getReporterPhone(), "The fault you reported (" + f.getReference() + ") has been fixed. Thank you.");
                    }
                }
                return null;
            }));
        } catch (RuntimeException e) {
            log.warn("Public reporter not texted: {}", e.getClass().getSimpleName());
        }
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 200 ? s.substring(0, 197) + "..." : s;
    }
}
