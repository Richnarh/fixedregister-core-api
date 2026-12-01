package com.pointregister.transfer.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.report.application.JasperPdf;
import com.pointregister.report.application.ReportDocument;
import com.pointregister.report.application.ReportLayouts;
import com.pointregister.storage.ObjectStorage;
import com.pointregister.transfer.domain.OrgTransfer;
import com.pointregister.transfer.domain.OrgTransferEvent;
import com.pointregister.transfer.domain.OrgTransferItem;
import com.pointregister.utils.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * The transfer certificate and its public check.
 * <ul>
 *   <li>The certificate (PDF, the same for both sides of a completed transfer): the transfer number and date, both
 *       organisations' names, codes and logos, the reason, the assets that changed hands (the sender's code and the
 *       receiver's, what each is, its serial number and condition at receipt), the price of a sale, who approved and
 *       who accepted, and a QR code to the public check page. Each side's copy carries its own organisation's
 *       name in the header.</li>
 *   <li>The public check ({@code /public/verify/transfer/{publicCode}}, no sign-in): only the number, the date, the two
 *       organisations' names and the number of assets, through {@code org_transfer_verify} (V48).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TransferCertificateService {
    private static final Logger log = LoggerFactory.getLogger(TransferCertificateService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final int LOGO_HEIGHT = 120;

    private final CrudService cs;
    private final TransferService transfers;
    private final ObjectStorage storage;
    private final TransactionTemplate publicRead;
    private final String webUrl;

    public TransferCertificateService(CrudService cs, TransferService transfers, ObjectStorage storage, PlatformTransactionManager tm,
                                      @Value("${app.web-url}") String webUrl) {
        this.cs = cs;
        this.transfers = transfers;
        this.storage = storage;
        this.publicRead = new TransactionTemplate(tm);
        this.publicRead.setReadOnly(true);
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
    }

    public record Pdf(String fileName, byte[] bytes) {
    }

    /** What the public check shows: nothing else of the transfer. */
    public record Verification(String number, OffsetDateTime completedAt, String sender, String receiver, long items) {
    }

    /**
     * {@code GET /org-transfers/{id}/certificate}: the certificate of a completed transfer, for either side. 404
     * {@code TRANSFER_NOT_FOUND}; 409 {@code TRANSFER_WRONG_STATUS} before it is completed.
     */
    public Pdf certificate(UUID id) {
        OrgTransfer t = transfers.visible(id);
        TransferRules.requireStatus(t.getStatus(), EnumSet.of(OrgTransfer.Status.COMPLETED));
        JsonNode completed = completedEvent(t);
        ReportDocument.TableBuilder rows = new ReportDocument.TableBuilder("Assets transferred", ReportLayouts.TRANSFER_CERTIFICATE);
        int n = 0;
        for (OrgTransferItem i : transfers.items(t.getId())) {
            if (i.getStatus() != OrgTransferItem.Status.RECEIVED) continue;
            JsonNode s = TransferService.JSON.readTree(i.getSnapshot());
            String what = join(text(s, "name"), text(s, "categoryName"));
            rows.row(++n, text(s, "externalCode"), i.getTargetCode(), what, text(s.path("identity"), "serial_number"),
                    label(i.getConditionReceipt()));
        }
        String byMe = transfers.isSender(t) ? t.getSenderOrgName() : t.getReceiverOrgName();
        ReportDocument d = new ReportDocument("Transfer certificate " + t.getNumber(), byMe, facts(t, completed, n),
                List.of(rows.build()), logos(t), checkUrl(t.getPublicCode()), true,
                List.of("For " + t.getSenderOrgName(), "For " + t.getReceiverOrgName()));
        return new Pdf("transfer-certificate-" + t.getNumber() + ".pdf", JasperPdf.render(d));
    }

    /** The certificate's facts: who, when, why, the price of a sale, who approved and accepted, and where to check it. */
    static List<ReportDocument.Fact> facts(OrgTransfer t, JsonNode completed, int assets) {
        List<ReportDocument.Fact> f = new ArrayList<>();
        f.add(new ReportDocument.Fact("Transfer", t.getNumber()));
        f.add(new ReportDocument.Fact("Date", t.getCompletedAt() == null ? "" : DATE.format(t.getCompletedAt())));
        f.add(new ReportDocument.Fact("From", t.getSenderOrgName() + " (" + t.getSenderOrgCode() + ")"));
        f.add(new ReportDocument.Fact("To", t.getReceiverOrgName() + " (" + t.getReceiverOrgCode() + ")"));
        String reason = label(t.getReason().name());
        if (t.getReasonNote() != null) reason += ": " + t.getReasonNote();
        f.add(new ReportDocument.Fact("Reason", reason));
        f.add(new ReportDocument.Fact("Hand-over", t.getHandoverMode() == OrgTransfer.HandoverMode.IMMEDIATE
                ? "On acceptance" : "Scanned out and in"));
        if (t.getPrice() != null && t.getPrice().signum() > 0) {
            f.add(new ReportDocument.Fact("Price", t.getCurrency() + " " + String.format(Locale.ENGLISH, "%,.2f", t.getPrice())));
        }
        f.add(new ReportDocument.Fact("Assets", String.valueOf(assets)));
        List<String> approvers = new ArrayList<>();
        if (completed != null) completed.path("approvedBy").forEach(a -> approvers.add(decision(a)));
        if (!approvers.isEmpty()) f.add(new ReportDocument.Fact("Approved by", String.join("; ", approvers)));
        JsonNode accepted = completed == null ? null : completed.get("acceptedBy");
        if (accepted != null && accepted.isObject()) f.add(new ReportDocument.Fact("Accepted by", decision(accepted)));
        return f;
    }

    // ---- the public check

    /**
     * {@code GET /public/verify/transfer/{publicCode}}: the agreed fields of a completed transfer, for anyone with its
     * code (no sign-in). 404 {@code NOT_FOUND} for an unknown code, or a transfer not completed.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public Verification verify(String publicCode) {
        if (publicCode == null || !publicCode.matches("^[A-Za-z0-9_-]{16,64}$")) throw verifyNotFound();
        Verification v = publicRead.execute(s -> cs.sql("SELECT number, completed_at, sender_name, receiver_name, items FROM org_transfer_verify(:code)")
                .param("code", publicCode)
                .list(r -> new Verification(r.getString("number"), toOffset(r.get("completed_at")), r.getString("sender_name"),
                        r.getString("receiver_name"), r.getLong("items")))
                .stream().findFirst().orElse(null));
        if (v == null) throw verifyNotFound();
        return v;
    }

    // ---- helpers

    private String checkUrl(String publicCode) {
        return publicCode == null ? null : webUrl + "/verify/transfer/" + publicCode;
    }

    /** The COMPLETED event's data (the approvers and the accepter), or null. */
    private JsonNode completedEvent(OrgTransfer t) {
        return OrgTransferEvent.query(cs.getEm()).where(OrgTransferEvent._transferId, t.getId())
                .andWhere(OrgTransferEvent._type, "COMPLETED").orderByDesc(OrgTransferEvent._at).list().stream().findFirst()
                .map(e -> TransferService.JSON.readTree(e.getData())).orElse(null);
    }

    /**
     * Both organisations' logos side by side (the sender's first), read through the directory (which gives each verified
     * organisation's logo, and nothing else of it); null when neither has one that can be drawn.
     */
    private byte[] logos(OrgTransfer t) {
        List<BufferedImage> images = new ArrayList<>();
        for (String code : List.of(t.getSenderOrgCode(), t.getReceiverOrgCode())) {
            String key = cs.sql("SELECT logo_key FROM org_directory_lookup(:code)").param("code", code)
                    .list(r -> r.getString("logo_key")).stream().filter(Objects::nonNull).findFirst().orElse(null);
            BufferedImage img = key == null ? null : image(key);
            if (img != null) images.add(img);
        }
        return images.isEmpty() ? null : sideBySide(images, LOGO_HEIGHT);
    }

    private BufferedImage image(String key) {
        try {
            ObjectStorage.checkKey(key);
            return storage.get(ObjectStorage.Bucket.PRIVATE, key).map(o -> {
                try {
                    return ImageIO.read(new ByteArrayInputStream(o.content()));
                } catch (IOException e) {
                    return null;
                }
            }).orElse(null);
        } catch (RuntimeException e) {
            log.debug("A logo could not be read for a transfer certificate: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** The images scaled to one height and drawn left to right with a gap, as a PNG. */
    static byte[] sideBySide(List<BufferedImage> images, int height) {
        int gap = height / 3;
        List<int[]> sizes = new ArrayList<>();
        int width = 0;
        for (BufferedImage img : images) {
            int w = Math.max(1, Math.min(height * 3, Math.round(img.getWidth() * (height / (float) img.getHeight()))));
            sizes.add(new int[]{w, height});
            width += w;
        }
        width += gap * (images.size() - 1);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            int x = 0;
            for (int i = 0; i < images.size(); i++) {
                g.drawImage(images.get(i), x, 0, sizes.get(i)[0], height, null);
                x += sizes.get(i)[0] + gap;
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(out, "png", bytes);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }

    private static String decision(JsonNode a) {
        String name = text(a, "name");
        String at = text(a, "at");
        String day = "";
        if (at != null) {
            try {
                day = DATE.format(OffsetDateTime.parse(at));
            } catch (RuntimeException e) {
                day = at;
            }
        }
        if (name == null || name.isBlank()) return day;
        return day.isEmpty() ? name : name + ", " + day;
    }

    private static String join(String a, String b) {
        if (a == null || a.isBlank()) return b == null ? "" : b;
        if (b == null || b.isBlank()) return a;
        return a + " · " + b;
    }

    private static String text(JsonNode node, String key) {
        JsonNode n = node == null ? null : node.get(key);
        return n == null || n.isNull() || n.isMissingNode() ? null : n.asString();
    }

    /** NEW and IN_TRANSIT read "New" and "In transit". */
    static String label(String code) {
        if (code == null || code.isEmpty()) return "";
        String s = code.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static OffsetDateTime toOffset(Object value) {
        if (value instanceof OffsetDateTime o) return o;
        if (value instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        return null;
    }

    private static ApiError verifyNotFound() {
        return new ApiError(HttpStatus.NOT_FOUND, "No completed transfer has this code.", "NOT_FOUND");
    }
}
