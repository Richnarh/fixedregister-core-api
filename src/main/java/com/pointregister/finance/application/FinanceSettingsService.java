package com.pointregister.finance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.finance.domain.FinanceSettings;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

/**
 * The organisation's finance settings (FINANCE_SETTINGS): framework (IAS 16 or IPSAS 17), the month the financial
 * year starts, the capitalisation threshold, the depreciation convention, the currency, four-eyes posting, and the tax
 * options to confirm with an adviser (a vehicle cost cap, part-year apportioning: off by default).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class FinanceSettingsService {
    private final CrudService cs;

    public FinanceSettingsService(CrudService cs) {
        this.cs = cs;
    }

    /** {@code version} is -1 until saved once. */
    public record SettingsView(FinanceSettings.Framework framework, int fyStartMonth, BigDecimal capThreshold,
                               FinanceSettings.Convention convention, String currency, boolean fourEyes, BigDecimal vehicleCostCap,
                               boolean partYearApportion, long version) {
    }

    /** Only the values sent change; {@code clearVehicleCostCap} drops the cap. */
    public record SettingsChange(Long version, FinanceSettings.Framework framework, Integer fyStartMonth, BigDecimal capThreshold,
                                 FinanceSettings.Convention convention, String currency, Boolean fourEyes, BigDecimal vehicleCostCap,
                                 Boolean clearVehicleCostCap, Boolean partYearApportion) {
    }

    public SettingsView settings() {
        FinanceSettings s = current(CurrentUser.organisationId());
        return view(s, s.getId() == null ? -1 : s.getVersion());
    }

    /** 400 {@code VERSION_REQUIRED}, {@code FY_START_INVALID}, {@code AMOUNT_INVALID}, {@code CURRENCY_INVALID}; 409 {@code VERSION_CONFLICT}. */
    @Transactional
    public SettingsView update(SettingsChange in) {
        UUID org = CurrentUser.organisationId();
        FinanceSettings s = row(org);
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (in.version() != (s == null ? -1 : s.getVersion())) {
            throw new ApiError(HttpStatus.CONFLICT, "The settings were changed by someone else. Reload them and try again.", "VERSION_CONFLICT");
        }
        if (s == null) {
            s = new FinanceSettings();
            s.setId(JavaUtils.genId());
            s.setOrganisationId(org);
        }
        if (in.framework() != null) s.setFramework(in.framework());
        if (in.fyStartMonth() != null) {
            if (in.fyStartMonth() < 1 || in.fyStartMonth() > 12) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "The financial year starts in a month from 1 to 12.", "FY_START_INVALID");
            }
            s.setFyStartMonth(in.fyStartMonth());
        }
        if (in.capThreshold() != null) s.setCapThreshold(FinanceRules.money(in.capThreshold()));
        if (in.convention() != null) s.setConvention(in.convention());
        if (in.currency() != null) {
            String c = in.currency().trim().toUpperCase(Locale.ROOT);
            if (!c.matches("^[A-Z]{3}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "Use a 3-letter currency code.", "CURRENCY_INVALID");
            s.setCurrency(c);
        }
        if (in.fourEyes() != null) s.setFourEyes(in.fourEyes());
        if (in.vehicleCostCap() != null) s.setVehicleCostCap(FinanceRules.money(in.vehicleCostCap()));
        if (Boolean.TRUE.equals(in.clearVehicleCostCap())) s.setVehicleCostCap(null);
        if (in.partYearApportion() != null) s.setPartYearApportion(in.partYearApportion());
        cs.save(s);
        cs.flush();
        return view(s, s.getVersion());
    }

    /** The saved row, or the defaults (not saved). */
    public FinanceSettings current(UUID org) {
        FinanceSettings s = row(org);
        return s != null ? s : new FinanceSettings();
    }

    private FinanceSettings row(UUID org) {
        return FinanceSettings.query(cs.getEm()).where(FinanceSettings._organisationId, org).andWhereIsNull(FinanceSettings._deletedAt).execute();
    }

    private static SettingsView view(FinanceSettings s, long version) {
        return new SettingsView(s.getFramework(), s.getFyStartMonth(), s.getCapThreshold(), s.getConvention(), s.getCurrency(),
                s.isFourEyes(), s.getVehicleCostCap(), s.isPartYearApportion(), version);
    }
}
