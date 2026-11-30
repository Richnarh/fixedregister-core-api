package com.pointregister.transfer.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.domain.Organisation;
import com.pointregister.transfer.domain.TransferSettings;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * An organisation's transfer settings, and finding another organisation to transfer to.
 * <ul>
 *   <li>Only verified organisations send or receive (403 {@code ORG_NOT_VERIFIED} for the caller's own).</li>
 *   <li>An exact organisation code always finds a verified, active organisation; a name search lists only those that
 *       show in the directory (on by default). Both answer only id, name, code, region and logo, through the
 *       {@code org_directory_*} functions (V41): row-level security hides every other organisation.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TransferSettingsService {
    private final CrudService cs;

    public TransferSettingsService(CrudService cs) {
        this.cs = cs;
    }

    public record SettingsView(int approversRequired, BigDecimal approvalThreshold, int expiryDays, boolean showInDirectory,
                               boolean verified, long version) {
    }

    public record SettingsChange(Long version, Integer approversRequired, BigDecimal approvalThreshold, Boolean clearThreshold,
                                 Integer expiryDays, Boolean showInDirectory) {
    }

    /** Another organisation as the directory shows it. */
    public record OrgCard(UUID id, String name, String code, String regionCode, boolean hasLogo, boolean verified) {
    }

    // ---- settings

    /** The caller's organisation's settings (the defaults while it has none saved). */
    public SettingsView settings() {
        TransferSettings s = row();
        boolean verified = verified(CurrentUser.organisationId());
        if (s == null) return new SettingsView(1, null, 14, true, verified, -1);
        return new SettingsView(s.getApproversRequired(), s.getApprovalThreshold(), s.getExpiryDays(), s.isShowInDirectory(), verified,
                s.getVersion());
    }

    /**
     * {@code PUT /organisation/transfer-settings}. 400 {@code APPROVERS_INVALID} (1 or 2), {@code EXPIRY_INVALID} (3 to 60
     * days), {@code PRICE_INVALID}, {@code VERSION_REQUIRED} (once saved); 409 {@code VERSION_CONFLICT}.
     */
    @Transactional
    public SettingsView update(SettingsChange in) {
        if (in.approversRequired() != null && in.approversRequired() != 1 && in.approversRequired() != 2) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "One or two approvers.", "APPROVERS_INVALID");
        }
        if (in.expiryDays() != null && (in.expiryDays() < 3 || in.expiryDays() > 60)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The receiver has 3 to 60 days to respond.", "EXPIRY_INVALID");
        }
        BigDecimal threshold = TransferRules.money(in.approvalThreshold());
        TransferSettings s = row();
        if (s == null) {
            s = new TransferSettings();
            s.setId(JavaUtils.genId());
            s.setOrganisationId(CurrentUser.organisationId());
        } else {
            if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
            if (in.version() != s.getVersion()) {
                throw new ApiError(HttpStatus.CONFLICT, "The settings were changed by someone else. Reload them and try again.",
                        "VERSION_CONFLICT");
            }
        }
        if (in.approversRequired() != null) s.setApproversRequired(in.approversRequired());
        if (threshold != null) s.setApprovalThreshold(threshold);
        if (Boolean.TRUE.equals(in.clearThreshold())) s.setApprovalThreshold(null);
        if (in.expiryDays() != null) s.setExpiryDays(in.expiryDays());
        if (in.showInDirectory() != null) s.setShowInDirectory(in.showInDirectory());
        cs.save(s);
        cs.flush();
        return settings();
    }

    /** The settings of the caller's organisation, for the workflow: approvers, threshold and expiry. */
    TransferSettings current() {
        TransferSettings s = row();
        if (s != null) return s;
        TransferSettings d = new TransferSettings();
        d.setApproversRequired(1);
        d.setExpiryDays(14);
        d.setShowInDirectory(true);
        return d;
    }

    private TransferSettings row() {
        return TransferSettings.query(cs.getEm()).where(TransferSettings._organisationId, CurrentUser.organisationId())
                .andWhereIsNull(TransferSettings._deletedAt).execute();
    }

    // ---- verification

    /** Whether this organisation (the caller's own) is verified. */
    boolean verified(UUID organisationId) {
        Organisation o = cs.findById(Organisation.class, organisationId).orElse(null);
        return o != null && o.getVerificationStatus() == Organisation.VerificationStatus.VERIFIED;
    }

    /** 403 {@code ORG_NOT_VERIFIED} unless the caller's organisation is verified. */
    void requireVerified() {
        if (!verified(CurrentUser.organisationId())) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Verify your organisation to use transfers.", "ORG_NOT_VERIFIED");
        }
    }

    // ---- the directory

    /**
     * {@code GET /organisations/lookup?code=}: a verified organisation by its exact code; 404 {@code ORG_NOT_FOUND} when
     * none (or it is the caller's own).
     */
    public OrgCard lookup(String code) {
        requireVerified();
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return find(c).orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "No verified organisation has this code.", "ORG_NOT_FOUND"));
    }

    /** {@code GET /organisations/directory?q=}: verified organisations listed in the directory whose name holds {@code q} (2+ characters). */
    public List<OrgCard> directory(String q) {
        requireVerified();
        String text = q == null ? "" : q.trim();
        if (text.length() < 2) return List.of();
        UUID me = CurrentUser.organisationId();
        return cs.sql("SELECT id, name, code, region_code, logo_key FROM org_directory_search(:q, 20)")
                .param("q", text)
                .list(r -> new OrgCard((UUID) r.get(0), (String) r.get(1), (String) r.get(2), (String) r.get(3), r.get(4) != null, true))
                .stream().filter(o -> !o.id().equals(me)).toList();
    }

    /** The verified organisation with this exact code, not the caller's own. */
    java.util.Optional<OrgCard> find(String code) {
        UUID me = CurrentUser.organisationId();
        return cs.sql("SELECT id, name, code, region_code, logo_key FROM org_directory_lookup(:code)")
                .param("code", code)
                .list(r -> new OrgCard((UUID) r.get(0), (String) r.get(1), (String) r.get(2), (String) r.get(3), r.get(4) != null, true))
                .stream().filter(o -> !o.id().equals(me)).findFirst();
    }
}
