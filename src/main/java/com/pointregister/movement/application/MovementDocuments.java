package com.pointregister.movement.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaService;
import com.pointregister.movement.application.MovementService.ItemView;
import com.pointregister.movement.application.MovementService.MovementView;
import com.pointregister.movement.domain.Movement;
import com.pointregister.movement.domain.MovementRules;
import com.pointregister.organisation.api.OrganisationDTO;
import com.pointregister.organisation.application.OrganisationService;
import com.pointregister.report.application.JasperPdf;
import com.pointregister.report.application.ReportDocument;
import com.pointregister.report.application.ReportLayouts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A movement's evidence and printouts: files attached to it (waybill, photos at dispatch and receipt, the signed
 * hand-over, the third party's receipt), the gate pass and the transfer note. All within the movement's reach.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MovementDocuments {
    static final String MEDIA_TARGET = "movement";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");

    public record Pdf(String fileName, byte[] bytes) {
    }

    private final MovementService movements;
    private final MediaService media;
    private final OrganisationService organisations;
    private final String webUrl;

    public MovementDocuments(MovementService movements, MediaService media, OrganisationService organisations,
                             @Value("${app.web-url}") String webUrl) {
        this.movements = movements;
        this.media = media;
        this.organisations = organisations;
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
    }

    public List<MediaService.MediaView> media(UUID id) {
        movements.visible(id);
        return media.listFor(MEDIA_TARGET, id);
    }

    /** Attaches an uploaded file as evidence: locked, it can no longer be changed or removed. */
    @Transactional
    public MediaService.MediaView attach(UUID id, UUID mediaId) {
        // the movement first: another organisation's id is 404 whatever is sent
        Movement m = movements.visible(id);
        if (mediaId == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the uploaded file.", "MEDIA_REQUIRED");
        if (m.getStatus() == Movement.Status.CANCELLED) {
            throw new ApiError(HttpStatus.CONFLICT, "A cancelled movement takes no more files.", "MOVEMENT_STATUS");
        }
        return media.attach(mediaId, MEDIA_TARGET, id, true);
    }

    /**
     * The gate pass: what leaves, and a QR code that opens the movement in the web app, where security checks the
     * assets against it. Only for an approved movement or one on its way (409 {@code MOVEMENT_STATUS} otherwise).
     */
    public Pdf gatePass(UUID id) {
        Movement m = movements.visible(id);
        if (m.getStatus() != Movement.Status.APPROVED && m.getStatus() != Movement.Status.IN_TRANSIT
                && m.getStatus() != Movement.Status.WITH_THIRD_PARTY) {
            throw new ApiError(HttpStatus.CONFLICT, "A gate pass is printed for an approved movement or one on its way; this one is "
                    + MovementRules.label(m.getStatus()) + ".", "MOVEMENT_STATUS");
        }
        MovementView v = movements.view(m);
        OrganisationDTO org = organisations.current();
        ReportDocument.TableBuilder rows = new ReportDocument.TableBuilder("Assets leaving", ReportLayouts.GATE_PASS);
        int n = 1;
        for (ItemView i : v.items()) {
            if (i.status() == com.pointregister.movement.domain.MovementItem.Status.RECEIVED) continue;
            rows.row(n++, i.code(), i.name(), i.categoryName(), label(i.conditionAtDispatch()));
        }
        List<ReportDocument.Fact> facts = new ArrayList<>();
        facts.add(new ReportDocument.Fact("Movement", m.getNumber()));
        facts.addAll(facts(v));
        facts.add(new ReportDocument.Fact("Check", "Scan the QR code to check the assets against this movement."));
        ReportDocument d = new ReportDocument("Gate pass " + m.getNumber(), org.getName(), facts, List.of(rows.build()), null,
                webUrl + "/movements/" + m.getId() + "/gate?o=" + org.getCode(), true, List.of("Released by", "Security"));
        return new Pdf("gate-pass-" + m.getNumber() + ".pdf", JasperPdf.render(d));
    }

    /** The transfer note: the movement, its assets with value and condition out and in, and signature lines. */
    public Pdf transferNote(UUID id) {
        Movement m = movements.visible(id);
        MovementView v = movements.view(m);
        OrganisationDTO org = organisations.current();
        ReportDocument.TableBuilder rows = new ReportDocument.TableBuilder("Assets", ReportLayouts.TRANSFER_NOTE);
        int n = 1;
        for (ItemView i : v.items()) {
            String state = i.difference() != null ? i.difference().name().toLowerCase()
                    + (i.resolution() != null ? ", " + i.resolution().name().toLowerCase().replace('_', ' ') : "")
                    : i.status().name().toLowerCase();
            rows.row(n++, i.code(), i.name(), i.value(), label(i.conditionAtDispatch()), label(i.conditionAtReceipt()), label(state));
        }
        String title = m.getType() == Movement.Type.THIRD_PARTY ? "Hand-over note" : m.getType() == Movement.Type.DISPOSAL
                ? "Disposal note" : "Transfer note";
        List<String> signatures = m.getType() == Movement.Type.THIRD_PARTY
                ? List.of("Handed over by", "Received by (third party)", "Returned to")
                : List.of("Dispatched by", "Carrier / driver", "Received by");
        List<ReportDocument.Fact> facts = new ArrayList<>();
        facts.add(new ReportDocument.Fact("Movement", m.getNumber()));
        facts.addAll(facts(v));
        ReportDocument d = new ReportDocument(title + " " + m.getNumber(), org.getName(), facts, List.of(rows.build()), null, null,
                true, signatures);
        return new Pdf(title.toLowerCase().replace(' ', '-') + "-" + m.getNumber() + ".pdf", JasperPdf.render(d));
    }

    private static List<ReportDocument.Fact> facts(MovementView v) {
        var s = v.movement();
        List<ReportDocument.Fact> f = new ArrayList<>();
        f.add(new ReportDocument.Fact("Type", label(s.type().name())));
        f.add(new ReportDocument.Fact("Status", label(s.status().name())));
        f.add(new ReportDocument.Fact("From", nz(s.fromBranchName())));
        String to = s.type() == Movement.Type.ORG_TRANSFER ? nz(s.toOrganisationName())
                : s.type() == Movement.Type.THIRD_PARTY || s.type() == Movement.Type.DISPOSAL
                ? nz(s.thirdPartyName()) : nz(s.toBranchName());
        f.add(new ReportDocument.Fact("To", to));
        if (s.purpose() != null) f.add(new ReportDocument.Fact("Purpose", label(s.purpose().name())));
        // a transfer's hand-over prints its transfer number
        if (s.reference() != null) {
            f.add(new ReportDocument.Fact(s.type() == Movement.Type.ORG_TRANSFER ? "Transfer" : "Reference", s.reference()));
        }
        f.add(new ReportDocument.Fact("Requested", s.requestedAt() == null ? "" : DATE.format(s.requestedAt()) + " by " + nz(v.requestedBy())));
        if (s.dispatchedAt() != null) f.add(new ReportDocument.Fact("Dispatched", DATE.format(s.dispatchedAt())
                + (v.dispatchedBy() == null ? "" : " by " + v.dispatchedBy())));
        if (s.expectedOn() != null) f.add(new ReportDocument.Fact(s.type() == Movement.Type.THIRD_PARTY ? "Return by" : "Expected",
                DATE.format(s.expectedOn())));
        if (v.carrier() != null) f.add(new ReportDocument.Fact("Carrier", v.carrier()));
        if (v.vehicleRegistration() != null) f.add(new ReportDocument.Fact("Vehicle", v.vehicleRegistration()));
        if (v.waybillNumber() != null) f.add(new ReportDocument.Fact("Waybill", v.waybillNumber()));
        f.add(new ReportDocument.Fact("Total value", money(s.totalValue(), s.currency())));
        if (v.agreedCharges() != null) f.add(new ReportDocument.Fact("Agreed charges", money(v.agreedCharges(), s.currency())));
        return f;
    }

    /** IN_TRANSIT and in_transit both read "In transit". */
    private static String label(String code) {
        if (code == null || code.isEmpty()) return code;
        String s = code.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String money(BigDecimal value, String currency) {
        return value == null ? "" : currency + " " + String.format("%,.2f", value);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
