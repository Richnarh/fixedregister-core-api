package com.pointregister.movement.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaService;
import com.pointregister.movement.application.MovementService.ItemView;
import com.pointregister.movement.application.MovementService.MovementView;
import com.pointregister.movement.domain.Movement;
import com.pointregister.movement.domain.MovementRules;
import com.pointregister.organisation.api.OrganisationDTO;
import com.pointregister.organisation.application.OrganisationService;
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
        if (mediaId == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the uploaded file.", "MEDIA_REQUIRED");
        Movement m = movements.visible(id);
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
        List<String[]> facts = facts(v);
        List<String[]> rows = new ArrayList<>();
        int n = 1;
        for (ItemView i : v.items()) {
            if (i.status() == com.pointregister.movement.domain.MovementItem.Status.RECEIVED) continue;
            rows.add(new String[]{String.valueOf(n++), nz(i.code()), nz(i.name()), nz(i.categoryName()), nz(i.conditionAtDispatch())});
        }
        MovementPdf.Document d = new MovementPdf.Document("Gate pass", org.getName(), m.getNumber(), facts,
                new String[]{"#", "Code", "Asset", "Category", "Condition"}, new float[]{4, 14, 40, 26, 14}, rows,
                webUrl + "/movements/" + m.getId() + "/gate?o=" + org.getCode(),
                List.of("Released by", "Security"), "Scan the code to check the assets against movement " + m.getNumber());
        return new Pdf("gate-pass-" + m.getNumber() + ".pdf", MovementPdf.render(d));
    }

    /** The transfer note: the movement, its assets with value and condition out and in, and signature lines. */
    public Pdf transferNote(UUID id) {
        Movement m = movements.visible(id);
        MovementView v = movements.view(m);
        OrganisationDTO org = organisations.current();
        List<String[]> rows = new ArrayList<>();
        int n = 1;
        for (ItemView i : v.items()) {
            String state = i.difference() != null ? i.difference().name().toLowerCase()
                    + (i.resolution() != null ? ", " + i.resolution().name().toLowerCase().replace('_', ' ') : "")
                    : i.status().name().toLowerCase();
            rows.add(new String[]{String.valueOf(n++), nz(i.code()), nz(i.name()), money(i.value(), v.movement().currency()),
                    nz(i.conditionAtDispatch()), nz(i.conditionAtReceipt()), state});
        }
        String title = m.getType() == Movement.Type.THIRD_PARTY ? "Hand-over note" : m.getType() == Movement.Type.DISPOSAL
                ? "Disposal note" : "Transfer note";
        List<String> signatures = m.getType() == Movement.Type.THIRD_PARTY
                ? List.of("Handed over by", "Received by (third party)", "Returned to")
                : List.of("Dispatched by", "Carrier / driver", "Received by");
        MovementPdf.Document d = new MovementPdf.Document(title, org.getName(), m.getNumber(), facts(v),
                new String[]{"#", "Code", "Asset", "Value", "Out", "In", "Status"}, new float[]{4, 14, 32, 14, 10, 10, 16}, rows,
                null, signatures, title + " " + m.getNumber() + " · " + org.getName());
        return new Pdf(title.toLowerCase().replace(' ', '-') + "-" + m.getNumber() + ".pdf", MovementPdf.render(d));
    }

    private static List<String[]> facts(MovementView v) {
        var s = v.movement();
        List<String[]> f = new ArrayList<>();
        f.add(new String[]{"TYPE", s.type().name().replace('_', ' ').toLowerCase()});
        f.add(new String[]{"STATUS", MovementRules.label(s.status())});
        f.add(new String[]{"FROM", nz(s.fromBranchName())});
        String to = s.type() == Movement.Type.THIRD_PARTY || s.type() == Movement.Type.DISPOSAL
                ? nz(s.thirdPartyName()) : nz(s.toBranchName());
        f.add(new String[]{"TO", to});
        if (s.purpose() != null) f.add(new String[]{"PURPOSE", s.purpose().name().replace('_', ' ').toLowerCase()});
        if (s.reference() != null) f.add(new String[]{"REFERENCE", s.reference()});
        f.add(new String[]{"REQUESTED", s.requestedAt() == null ? "" : DATE.format(s.requestedAt()) + " by " + nz(v.requestedBy())});
        if (s.dispatchedAt() != null) f.add(new String[]{"DISPATCHED", DATE.format(s.dispatchedAt())});
        if (s.expectedOn() != null) f.add(new String[]{s.type() == Movement.Type.THIRD_PARTY ? "RETURN BY" : "EXPECTED", DATE.format(s.expectedOn())});
        if (v.carrier() != null) f.add(new String[]{"CARRIER", v.carrier()});
        if (v.vehicleRegistration() != null) f.add(new String[]{"VEHICLE", v.vehicleRegistration()});
        if (v.waybillNumber() != null) f.add(new String[]{"WAYBILL", v.waybillNumber()});
        f.add(new String[]{"TOTAL VALUE", money(s.totalValue(), s.currency())});
        if (v.agreedCharges() != null) f.add(new String[]{"AGREED CHARGES", money(v.agreedCharges(), s.currency())});
        return f;
    }

    private static String money(BigDecimal value, String currency) {
        return value == null ? "" : currency + " " + String.format("%,.2f", value);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
