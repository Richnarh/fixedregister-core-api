package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.MaintenanceSettings;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * The organisation's maintenance settings (MAINTENANCE_SETTINGS): service-level targets per priority, the extra-cost
 * tolerance, the repair-or-replace %, public fault reporting (off until turned on) and the default lead time. An
 * organisation that never saved them has the defaults.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MaintenanceSettingsService {
    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<WorkOrder.Priority, MaintenanceRules.Target>> TARGETS = new TypeReference<>() {
    };

    private final CrudService cs;

    public MaintenanceSettingsService(CrudService cs) {
        this.cs = cs;
    }

    /** {@code targets} holds every priority (the defaults where none is set); {@code version} is -1 until saved once. */
    public record SettingsView(Map<WorkOrder.Priority, MaintenanceRules.Target> targets, BigDecimal extraCostTolerance,
                               BigDecimal repairReplacePercent, boolean publicFaults, int defaultLeadDays, long version) {
    }

    /** Only the values sent change; {@code targets} replaces the organisation's targets (left-out priorities take the default). */
    public record SettingsChange(Long version, Map<WorkOrder.Priority, MaintenanceRules.Target> targets, BigDecimal extraCostTolerance,
                                 BigDecimal repairReplacePercent, Boolean publicFaults, Integer defaultLeadDays) {
    }

    public SettingsView settings() {
        MaintenanceSettings s = current();
        return view(s, s.getId() == null ? -1 : s.getVersion());
    }

    /**
     * 400 {@code VERSION_REQUIRED}, {@code TARGETS_INVALID}, {@code TOLERANCE_INVALID}, {@code PERCENT_INVALID},
     * {@code LEAD_DAYS_INVALID}; 409 {@code VERSION_CONFLICT}.
     */
    @Transactional
    public SettingsView update(SettingsChange in) {
        MaintenanceSettings s = row();
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        long current = s == null ? -1 : s.getVersion();
        if (in.version() != current) {
            throw new ApiError(HttpStatus.CONFLICT, "The settings were changed by someone else. Reload them and try again.", "VERSION_CONFLICT");
        }
        if (s == null) {
            s = new MaintenanceSettings();
            s.setId(JavaUtils.genId());
            s.setOrganisationId(CurrentUser.organisationId());
        }
        if (in.targets() != null) s.setPriorityTargets(JSON.writeValueAsString(MaintenanceRules.targets(in.targets())));
        if (in.extraCostTolerance() != null) {
            if (in.extraCostTolerance().signum() < 0 || in.extraCostTolerance().compareTo(BigDecimal.valueOf(1000)) > 0) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The tolerance is 0 to 1000 %.", "TOLERANCE_INVALID");
            }
            s.setExtraCostTolerance(in.extraCostTolerance());
        }
        if (in.repairReplacePercent() != null) {
            if (in.repairReplacePercent().compareTo(BigDecimal.ONE) < 0 || in.repairReplacePercent().compareTo(BigDecimal.valueOf(1000)) > 0) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The repair-or-replace threshold is 1 to 1000 %.", "PERCENT_INVALID");
            }
            s.setRepairReplacePercent(in.repairReplacePercent());
        }
        if (in.publicFaults() != null) s.setPublicFaults(in.publicFaults());
        if (in.defaultLeadDays() != null) {
            if (in.defaultLeadDays() < 0 || in.defaultLeadDays() > 365) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The lead time is 0 to 365 days.", "LEAD_DAYS_INVALID");
            }
            s.setDefaultLeadDays(in.defaultLeadDays());
        }
        cs.save(s);
        cs.flush();
        return view(s, s.getVersion());
    }

    /** The saved row, or one with the defaults (not saved) when there is none. */
    public MaintenanceSettings current() {
        return current(CurrentUser.organisationId());
    }

    /** As {@link #current()}, for an organisation named (the nightly scheduler has no signed-in person). */
    public MaintenanceSettings current(UUID organisationId) {
        MaintenanceSettings s = row(organisationId);
        return s != null ? s : new MaintenanceSettings();
    }

    /** The organisation's own targets (no defaults filled in). */
    public Map<WorkOrder.Priority, MaintenanceRules.Target> orgTargets(UUID organisationId) {
        return parseTargets(current(organisationId).getPriorityTargets());
    }

    static Map<WorkOrder.Priority, MaintenanceRules.Target> parseTargets(String json) {
        if (json == null || json.isBlank()) return new EnumMap<>(WorkOrder.Priority.class);
        Map<WorkOrder.Priority, MaintenanceRules.Target> m = JSON.readValue(json, TARGETS);
        return m == null ? new EnumMap<>(WorkOrder.Priority.class) : m;
    }

    private MaintenanceSettings row() {
        return row(CurrentUser.organisationId());
    }

    private MaintenanceSettings row(UUID org) {
        return MaintenanceSettings.query(cs.getEm()).where(MaintenanceSettings._organisationId, org)
                .andWhereIsNull(MaintenanceSettings._deletedAt).execute();
    }

    private static SettingsView view(MaintenanceSettings s, long version) {
        Map<WorkOrder.Priority, MaintenanceRules.Target> own = parseTargets(s.getPriorityTargets());
        Map<WorkOrder.Priority, MaintenanceRules.Target> all = new EnumMap<>(WorkOrder.Priority.class);
        for (WorkOrder.Priority p : WorkOrder.Priority.values()) all.put(p, MaintenanceRules.target(p, null, own));
        return new SettingsView(all, s.getExtraCostTolerance(), s.getRepairReplacePercent(), s.isPublicFaults(), s.getDefaultLeadDays(),
                version);
    }
}
