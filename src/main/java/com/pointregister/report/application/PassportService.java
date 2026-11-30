package com.pointregister.report.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.application.ConditionService;
import com.pointregister.asset.application.CustodyService;
import com.pointregister.exception.ApiError;
import com.pointregister.media.application.MediaService;
import com.pointregister.movement.application.MovementService;
import com.pointregister.organisation.api.OrganisationDTO;
import com.pointregister.organisation.application.OrganisationService;
import com.pointregister.report.application.ReportDocument.Fact;
import com.pointregister.report.application.ReportDocument.TableBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * An asset's passport: one PDF with everything known about it. Its details and photo, a QR code that opens it, and
 * its whole life: every ledger event, who held it, the movements it went on, and its damage reports. Only for an
 * asset the person can see (404 otherwise).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class PassportService {
    private final AssetService assets;
    private final CustodyService custody;
    private final ConditionService condition;
    private final MovementService movements;
    private final MediaService media;
    private final OrganisationService organisations;
    private final String webUrl;

    public PassportService(AssetService assets, CustodyService custody, ConditionService condition, MovementService movements,
                           MediaService media, OrganisationService organisations, @Value("${app.web-url}") String webUrl) {
        this.assets = assets;
        this.custody = custody;
        this.condition = condition;
        this.movements = movements;
        this.media = media;
        this.organisations = organisations;
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
    }

    public ReportService.File passport(UUID assetId) {
        AssetService.AssetView a = assets.get(assetId);
        OrganisationDTO org = organisations.current();
        List<Fact> facts = new ArrayList<>();
        fact(facts, "Code", a.code());
        fact(facts, "Tag", a.tagCode());
        fact(facts, "Sector", a.sectorCode());
        fact(facts, "Category", a.categoryName());
        fact(facts, "Branch", a.branchName());
        fact(facts, "Status", ReportService.label(a.status() == null ? null : a.status().name()));
        fact(facts, "Condition", ReportService.label(a.currentCondition() == null ? null : a.currentCondition().name())
                + (a.acquiredCondition() == null ? "" : " (acquired " + a.acquiredCondition().name().toLowerCase(Locale.ROOT) + ")"));
        fact(facts, "Acquired", a.acquisitionDate() == null ? null : a.acquisitionDate().toString());
        fact(facts, "Cost", a.acquisitionCost() == null ? null : a.currency() + " " + String.format("%,.2f", a.acquisitionCost()));
        fact(facts, "Supplier", a.supplier());
        fact(facts, "Invoice", a.invoiceNumber());
        fact(facts, "Registered", ReportDocument.text(a.createdAt()));
        fact(facts, "Description", a.description());
        if (a.attributes() != null && a.attributes().isObject()) {
            a.attributes().properties().forEach(e -> fact(facts, e.getKey(), e.getValue().isValueNode() ? e.getValue().asString()
                    : e.getValue().toString()));
        }

        TableBuilder history = new TableBuilder("History").text("#", 4).text("When", 14).text("Event", 22).text("By", 22)
                .text("Changes", 60);
        for (AssetService.EventView e : assets.events(assetId)) {
            history.row(e.seq(), e.occurredAt(), ReportService.label(e.type()), e.actorEmail(), changes(e));
        }
        TableBuilder held = new TableBuilder("Custody").text("Kind", 12).text("Out", 14).text("Due", 14).text("Returned", 14)
                .text("Condition out", 12).text("Condition back", 12).text("Acknowledged", 14);
        custody.history(assetId).forEach(c -> held.row(ReportService.label(c.kind().name()), c.outAt(), c.dueAt(), c.returnedAt(),
                c.outCondition() == null ? null : ReportService.label(c.outCondition().name()),
                c.returnCondition() == null ? null : ReportService.label(c.returnCondition().name()), c.acknowledgedAt()));
        TableBuilder moved = new TableBuilder("Movements").text("Number", 14).text("Type", 14).text("Status", 12).text("From", 18)
                .text("To", 18).text("Requested", 14).text("Dispatched", 14);
        movements.forAsset(assetId).forEach(m -> moved.row(m.number(), ReportService.label(m.type().name()),
                ReportService.label(m.status().name()), m.fromBranchName(), m.thirdPartyName() != null ? m.thirdPartyName() : m.toBranchName(),
                m.requestedAt(), m.dispatchedAt()));
        TableBuilder damage = new TableBuilder("Damage").text("Occurred", 10).text("Cause", 14).text("Severity", 12).text("Status", 10)
                .number("Estimate", 12).text("Resolution", 14).text("Description", 40);
        condition.damageReports(assetId).forEach(d -> damage.row(d.occurredOn(), ReportService.label(d.cause().name()),
                ReportService.label(d.severity().name()), ReportService.label(d.status().name()), d.costEstimate(),
                d.resolution() == null ? null : ReportService.label(d.resolution().name()), d.description()));

        byte[] photo = media.firstDrawablePhoto("asset", assetId).orElse(null);
        String qr = a.code() == null ? null : scanUrl(a.code(), org.getCode());
        ReportDocument d = new ReportDocument("Asset passport: " + a.name(), org.getName(), facts,
                List.of(history.build(), held.build(), moved.build(), damage.build()), photo, qr);
        String name = "passport-" + (a.code() == null ? a.id().toString() : a.code().replaceAll("[^A-Za-z0-9._-]", "_")) + ".pdf";
        return new ReportService.File(name, ReportWriter.Format.PDF.contentType, ReportWriter.write(d, ReportWriter.Format.PDF));
    }

    /** What an event changed, as "field: old -> new" (nothing for an event that changed nothing). */
    static String changes(AssetService.EventView e) {
        if (e.data() == null || !e.data().isObject()) return "";
        var changes = e.data().has("changes") ? e.data().get("changes") : "UPDATED".equals(e.type()) ? e.data() : null;
        StringJoiner j = new StringJoiner("; ");
        if (changes != null && changes.isObject()) {
            changes.properties().forEach(c -> {
                if (c.getValue().isArray() && c.getValue().size() == 2) {
                    j.add(c.getKey() + ": " + show(c.getValue().get(0)) + " -> " + show(c.getValue().get(1)));
                }
            });
        }
        if (e.data().has("movementNumber")) j.add("movement " + e.data().get("movementNumber").asString());
        if (e.data().has("note")) j.add(e.data().get("note").asString());
        return j.toString();
    }

    private static String show(tools.jackson.databind.JsonNode v) {
        return v == null || v.isNull() ? "-" : v.isValueNode() ? v.asString() : v.toString();
    }

    private static void fact(List<Fact> facts, String label, String value) {
        if (value != null && !value.isBlank()) facts.add(new Fact(label, value));
    }

    /** The same URL the asset's label opens: {@code <web>/scan/<code>?o=<organisation code>}. */
    String scanUrl(String code, String organisationCode) {
        String url = webUrl + "/scan/" + URLEncoder.encode(code, StandardCharsets.UTF_8).replace("+", "%20");
        return organisationCode == null ? url : url + "?o=" + URLEncoder.encode(organisationCode, StandardCharsets.UTF_8);
    }
}
