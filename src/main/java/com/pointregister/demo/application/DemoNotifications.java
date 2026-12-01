package com.pointregister.demo.application;

import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.notification.application.*;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Notifications and reminders (Phase 7 Part B): the organisation's sender name and sign-off, the date fields tracked
 * (warranty ends, next calibration, and any expiry, renewal, insurance or licence date), reminder rules (warranties
 * with texts to custodians and escalation to Admins, calibrations to technicians, and a rule for every other kind),
 * today's reminders sent as the nightly job would, a few finance notices, some already read, and a delivery log with
 * sent, delivered, failed and fallback rows. The delivery rows are records only: their addresses are the demo's own
 * and nothing is sent for them.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoNotifications {
    private static final Logger log = LoggerFactory.getLogger(DemoNotifications.class);
    private static final List<String> TRACKED = List.of("expir", "renew", "insur", "licen", "roadworth", "calibration_due", "due");

    private final DemoOrganisations orgs;
    private final CrudService cs;
    private final NotificationCentre centre;
    private final NotificationService notices;
    private final TrackedFields fields;
    private final TrackedDateService tracked;
    private final RenewalService renewals;
    private final TransactionTemplate tx;

    DemoNotifications(DemoOrganisations orgs, CrudService cs, NotificationCentre centre, NotificationService notices, TrackedFields fields,
                      TrackedDateService tracked, RenewalService renewals, PlatformTransactionManager tm) {
        this.orgs = orgs;
        this.cs = cs;
        this.centre = centre;
        this.notices = notices;
        this.fields = fields;
        this.tracked = tracked;
        this.renewals = renewals;
        this.tx = new TransactionTemplate(tm);
    }

    // ---- Ridgeview

    void ridgeview(DemoContext d) {
        if (orgs.has(d, "reminder_rule")) {
            log.info("Demo data: {} has its reminders already", d.name);
            return;
        }
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " notifications");
        setUp(d, c);
        d.as("owner", () -> c.run("reminder rule", () -> tracked.saveRule(null, new TrackedDateService.RuleIn(null, "calibration_due", null,
                List.of(30, 7, 0), 7, new TrackedDateService.Who(false, true, List.of("TECHNICIAN"), List.of()),
                List.of(new TrackedDateService.Escalation(7, new TrackedDateService.Who(false, false, List.of("ADMIN"), List.of()))),
                List.of("IN_APP"), true))));
        c.run("reminders sent", () -> renewals.remindNow(d.org, AppTime.today()));
        financeNotices(d, c);
        d.as("owner", () -> {
            List<NotificationCentre.NotificationView> unread = centre.list(true, Pagination.pageRequest(0, 10, 10)).pageResult();
            for (int i = 0; i < unread.size() && i < 3; i++) {
                UUID id = unread.get(i).id();
                c.run("notice read", () -> centre.read(id));
            }
        });
        deliveries(d, c);
        c.report();
    }

    // ---- the load-test organisations

    /** Tracked dates, the general rules and today's reminders. */
    void volume(DemoContext d) {
        if (orgs.has(d, "reminder_rule")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " notifications");
        setUp(d, c);
        c.run("reminders sent", () -> renewals.remindNow(d.org, AppTime.today()));
        c.report();
    }

    // ---- the parts

    /** Whether the demo tracks a date field: expiries, renewals, insurance, licences, roadworthiness and due dates. */
    static boolean tracks(String key) {
        return key != null && TRACKED.stream().anyMatch(key::contains);
    }

    /** Sender name and sign-off, the tracked date fields, a warranty rule (texts to custodians) and a rule for every kind. */
    private void setUp(DemoContext d, DemoVolume.Counter c) {
        d.as("owner", () -> {
            c.run("notification settings", () -> {
                NotificationCentre.SettingsView s = centre.settings();
                centre.setSettings(new NotificationCentre.SettingsChange(s.version(), d.name, null, "The " + d.name + " asset team", null, null, null));
            });
            for (TrackedFields.FieldView f : fields.list()) {
                if (f.tracked() || !tracks(f.key())) continue;
                c.run("date field tracked", () -> fields.set(f.id(), true));
            }
            c.run("reminder rule", () -> tracked.saveRule(null, new TrackedDateService.RuleIn(null, "warranty_expiry", null,
                    List.of(90, 30, 7, 0), 7, new TrackedDateService.Who(true, true, List.of(), List.of()),
                    List.of(new TrackedDateService.Escalation(14, new TrackedDateService.Who(false, false, List.of("ADMIN"), List.of()))),
                    List.of("IN_APP", "EMAIL", "SMS"), true)));
            c.run("reminder rule", () -> tracked.saveRule(null, new TrackedDateService.RuleIn(null, "*", null, List.of(60, 30, 7, 0), 7,
                    new TrackedDateService.Who(true, true, List.of(), List.of()), List.of(), List.of("IN_APP", "EMAIL"), true)));
        });
    }

    /** A run waiting for review and a period posted, as the finance screens would announce them. */
    private void financeNotices(DemoContext d, DemoVolume.Counter c) {
        if (!d.people.containsKey("finance")) return;
        List<UUID> finance = List.of(d.membership("finance"));
        List<UUID> heads = new ArrayList<>(List.of(d.membership("owner")));
        heads.addAll(finance);
        d.as("owner", () -> {
            c.run("notice", () -> tx.executeWithoutResult(s -> notices.publish(NotificationService.Event.of("FINANCE_RUN_REVIEW", d.org, finance,
                    "This month's depreciation run is ready for review",
                    "The draft run for " + AppTime.today().getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
                            + " is ready. Review it, then post it.").about(null, null, "/finance/runs").once("DEMO:FINANCE_RUN_REVIEW"))));
            c.run("notice", () -> tx.executeWithoutResult(s -> notices.publish(NotificationService.Event.of("FINANCE_PERIOD_POSTED", d.org, heads,
                    "Last month's depreciation is posted",
                    "Last month's run was posted and the period closed. Its journal lines are ready to export.")
                    .about(null, null, "/finance/journal").once("DEMO:FINANCE_PERIOD_POSTED"))));
        });
    }

    /**
     * Delivery log rows of each kind for the latest notices: delivered and failed emails, a text sent with its cost and
     * one that fell back to email. Records only (never queued), at the demo's own addresses.
     */
    private void deliveries(DemoContext d, DemoVolume.Counter c) {
        d.as("owner", () -> c.run("delivery log", () -> tx.executeWithoutResult(s -> {
            List<UUID> latest = cs.sql("SELECT id FROM notification WHERE organisation_id = :org AND deleted_at IS NULL ORDER BY created_at DESC LIMIT 8")
                    .param("org", d.org).list(r -> (UUID) r.get(0));
            OffsetDateTime now = AppTime.now();
            String[][] rows = {
                    {"EMAIL", "DELIVERED", d.email("manager"), null, null},
                    {"EMAIL", "DELIVERED", d.email("finance"), null, null},
                    {"EMAIL", "FAILED", "returns" + d.domain, "Mailbox unavailable (demo)", null},
                    {"SMS", "SENT", "+233200000101", null, "0.0350"},
                    {"SMS", "DELIVERED", "+233200000102", null, "0.0350"},
                    {"SMS", "FALLBACK", "+233200000103", "The monthly text allowance is used: sent by email.", null},
                    {"SMS", "FAILED", "+233200000104", "Number unreachable (demo)", "0.0350"},
            };
            for (int i = 0; i < rows.length && i < latest.size(); i++) {
                String[] r = rows[i];
                boolean failed = "FAILED".equals(r[1]);
                cs.sql("""
                                INSERT INTO delivery (id, organisation_id, notification_id, channel, to_address, status, attempts, provider, error, cost,
                                                      sent_at, delivered_at, created_at, created_by)
                                VALUES (:id, :org, :n, :channel, :to, :status, :attempts, :provider, :error, :cost, :sent, :delivered, :at, 'demo-data')""")
                        .param("id", JavaUtils.genId()).param("org", d.org).param("n", latest.get(i)).param("channel", r[0]).param("to", r[2])
                        .param("status", r[1]).param("attempts", failed ? 6 : 1).param("provider", "EMAIL".equals(r[0]) ? "demo-mail" : "demo-sms")
                        .param("error", r[3]).param("cost", r[4] == null ? null : new BigDecimal(r[4]))
                        .param("sent", failed || "FALLBACK".equals(r[1]) ? null : now.minusHours(2 + i))
                        .param("delivered", "DELIVERED".equals(r[1]) ? now.minusHours(1 + i) : null).param("at", now.minusHours(3 + i)).update();
            }
        })));
    }
}
