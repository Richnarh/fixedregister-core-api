package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.transfer.application.TransferHandoverService;
import com.pointregister.transfer.application.TransferReceiving;
import com.pointregister.transfer.application.TransferService;
import com.pointregister.transfer.application.TransferSettingsService;
import com.pointregister.transfer.domain.OrgTransfer;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

/**
 * Transfers between organisations: a second verified organisation, "Harbourline Logistics (Demo)", and transfers
 * between it and Ridgeview in each state: completed (scanned out and in), in transit, waiting for the receiver,
 * waiting for the sender's approval, and a draft.
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoTransfers {
    private static final Logger log = LoggerFactory.getLogger(DemoTransfers.class);
    static final String HARBOURLINE = "Harbourline Logistics (Demo)";

    private final DemoOrganisations orgs;
    private final DemoVolume volume;
    private final TransferService transfers;
    private final TransferHandoverService handover;
    private final TransferReceiving receiving;
    private final TransferSettingsService transferSettings;
    private final List<com.pointregister.asset.application.AssetHold> holds;
    private final org.springframework.transaction.support.TransactionTemplate readTx;

    DemoTransfers(DemoOrganisations orgs, DemoVolume volume, TransferService transfers, TransferHandoverService handover,
                  TransferReceiving receiving, TransferSettingsService transferSettings,
                  List<com.pointregister.asset.application.AssetHold> holds,
                  org.springframework.transaction.PlatformTransactionManager transactions) {
        this.holds = holds;
        this.readTx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        this.readTx.setReadOnly(true);
        this.orgs = orgs;
        this.volume = volume;
        this.transfers = transfers;
        this.handover = handover;
        this.receiving = receiving;
        this.transferSettings = transferSettings;
    }

    void build(DemoContext ridgeview) {
        DemoContext harbour = orgs.context(HARBOURLINE, "@harbourline.test", 4242);
        if (orgs.exists(harbour.email("owner"))) {
            log.info("Demo data: {} exists already", HARBOURLINE);
            return;
        }
        volume.harbourline(harbour);
        orgs.verify(ridgeview);
        String ridgeviewCode = orgs.code(ridgeview);
        String harbourCode = orgs.code(harbour);
        DemoVolume.Counter c = new DemoVolume.Counter("transfers");
        // both listed in the directory; transfers over GHS 50,000 need two approvers at Ridgeview
        c.run("settings", () -> ridgeview.as("owner", () -> {
            var s = transferSettings.settings();
            return transferSettings.update(new TransferSettingsService.SettingsChange(s.version(), 2, new BigDecimal("50000"), null, 14, true));
        }));
        c.run("settings", () -> harbour.as("owner", () -> {
            var s = transferSettings.settings();
            return transferSettings.update(new TransferSettingsService.SettingsChange(s.version(), 1, null, null, 21, true));
        }));
        List<AssetService.AssetView> fromTema = ridgeview.as("manager", () -> movable(ridgeview, "tema", 6));
        List<AssetService.AssetView> fromHarbour = harbour.as("manager", () -> movable(harbour, "tema.port", 6));
        // 1. completed: two printers sold to Harbourline, scanned out at Tema and in at the port
        if (fromTema.size() >= 2) c.run("transfer (completed)", () -> {
            UUID id = send(ridgeview, harbourCode, "tema", OrgTransfer.Reason.SALE, OrgTransfer.HandoverMode.SCAN, new BigDecimal("4000"),
                    fromTema.subList(0, 2), "Sold with their service history");
            accept(harbour, id, "tema.port");
            dispatch(ridgeview, id);
            receive(harbour, id);
        });
        // 2. in transit: accepted and scanned out, not received yet
        if (fromTema.size() >= 4) c.run("transfer (in transit)", () -> {
            UUID id = send(ridgeview, harbourCode, "tema", OrgTransfer.Reason.PROJECT_HANDOVER, OrgTransfer.HandoverMode.SCAN, null,
                    fromTema.subList(2, 4), "Equipment of the port project, handed over at its end");
            accept(harbour, id, "takoradi.port");
            dispatch(ridgeview, id);
        });
        // 3. waiting for Ridgeview: a donation from Harbourline
        if (fromHarbour.size() >= 3) c.run("transfer (to accept)", () -> send(harbour, ridgeviewCode, null, OrgTransfer.Reason.DONATION,
                OrgTransfer.HandoverMode.SCAN, null, fromHarbour.subList(0, 3), "Office furniture for the Takoradi office"));
        // 4. a draft at Ridgeview
        if (fromTema.size() >= 5) c.run("transfer (draft)", () -> ridgeview.as("manager", () -> {
            TransferService.TransferView t = transfers.create(new TransferService.NewTransfer(harbourCode, ridgeview.branch.get("tema"),
                    OrgTransfer.Reason.LEASE_END, null, OrgTransfer.HandoverMode.SCAN, null, "GHS", null, null));
            return transfers.setItems(t.id(), new TransferService.Items(t.version(), List.of(item(fromTema.get(4)))));
        }));
        c.report();
        log.info("Demo data: {} built; sign in as owner{} with password {}", HARBOURLINE, harbour.domain, DemoSeeder.PASSWORD);
    }

    /** Drafted by the asset manager, items set, submitted, and approved by the owner (and the admin when two are needed). */
    private UUID send(DemoContext d, String receiverCode, String branchKey, OrgTransfer.Reason reason, OrgTransfer.HandoverMode mode,
                      BigDecimal price, List<AssetService.AssetView> items, String note) {
        UUID branch = branchKey == null ? items.getFirst().branchId() : d.branch.get(branchKey);
        TransferService.TransferView t = d.as("manager", () -> transfers.create(new TransferService.NewTransfer(receiverCode, branch, reason, null,
                mode, price, price == null ? null : "GHS", price == null ? null : "Payment within 30 days", note)));
        TransferService.TransferView withItems = d.as("manager", () -> transfers.setItems(t.id(), new TransferService.Items(t.version(),
                items.stream().map(DemoTransfers::item).toList())));
        TransferService.TransferView submitted = d.as("manager", () -> transfers.submit(withItems.id(), new TransferService.Decision(withItems.version(),
                null)));
        TransferService.TransferView now = submitted;
        for (String approver : List.of("owner", "admin")) {
            if (now.status() != OrgTransfer.Status.PENDING_SENDER_APPROVAL || !d.people.containsKey(approver)) break;
            TransferService.TransferView before = now;
            now = d.as(approver, () -> transfers.approve(before.id(), new TransferService.Decision(before.version(), "Approved")));
        }
        return t.id();
    }

    private static TransferService.ItemIn item(AssetService.AssetView a) {
        return new TransferService.ItemIn(a.id(), null, true, List.of(), true, true, List.of());
    }

    /** The receiver maps every item to the category it had and a room of the branch, then accepts. */
    private void accept(DemoContext d, UUID id, String branchKey) {
        d.as("owner", () -> {
            TransferReceiving.Preview p = receiving.preview(id);
            UUID room = volume.roomOf(d, branchKey);
            UUID category = d.leaves("GENERAL_BUSINESS").getFirst().id();
            List<TransferReceiving.ItemMapping> items = new ArrayList<>();
            for (TransferReceiving.PreviewItem i : p.items()) {
                items.add(new TransferReceiving.ItemMapping(i.id(), i.categoryId() != null ? i.categoryId() : category, room, null, true, null, null, null));
            }
            TransferReceiving.Preview mapped = receiving.map(id, new TransferReceiving.Mapping(p.transfer().version(), d.branch.get(branchKey), items));
            return receiving.accept(id, new TransferReceiving.Acceptance(mapped.transfer().version(), "Accepted; collect from the gate",
                    List.of(d.document("Acceptance letter"))));
        });
    }

    private void dispatch(DemoContext d, UUID id) {
        d.as("owner", () -> {
            TransferService.TransferView t = transfers.get(id);
            List<TransferHandoverService.Scan> scans = transfers.senderItems(id).stream()
                    .map(i -> new TransferHandoverService.Scan(i.id(), i.assetCode(), Asset.Condition.GOOD, null)).toList();
            return handover.dispatch(id, new TransferHandoverService.Dispatch(t.version(), scans, "Kofi Transport", "GT 4471-21", "WB-88120",
                    AppTime.today().plusDays(2), null, null));
        });
    }

    private void receive(DemoContext d, UUID id) {
        d.as("owner", () -> {
            TransferReceiving.Preview p = receiving.preview(id);
            List<TransferHandoverService.ReceiptLine> lines = p.items().stream()
                    .map(i -> new TransferHandoverService.ReceiptLine(i.id(), null, TransferHandoverService.Outcome.RECEIVED, Asset.Condition.GOOD, null))
                    .toList();
            return handover.receive(id, new TransferHandoverService.Receipt(p.transfer().version(), lines, null, null));
        });
    }

    /**
     * Assets of the branch that can leave, as they are now: in use or in store, held by nobody, cheap, and none the
     * other parts of the demo tell a story with (work orders, movements, exits).
     */
    private List<AssetService.AssetView> movable(DemoContext d, String branchKey, int max) {
        UUID branch = d.branch.get(branchKey);
        Set<String> story = Set.of("HP LaserJet printer", "Toyota Hilux pickup", "Diesel generator");
        List<AssetService.AssetView> candidates = d.created.stream().filter(a -> a.branchId().equals(branch)
                && a.acquisitionCost() != null && a.acquisitionCost().compareTo(new BigDecimal("8000")) < 0
                && story.stream().noneMatch(a.name()::startsWith)).toList();
        return d.live(candidates, a -> DemoContext.free(a) && a.branchId().equals(branch) && unheld(a.id()), max);
    }

    /** Nothing holds it for the handover or for leaving the organisation; read in a transaction, where the organisation's rows show. */
    private boolean unheld(UUID asset) {
        return Boolean.TRUE.equals(readTx.execute(s -> holds.stream().allMatch(h ->
                h.holds(List.of(asset), com.pointregister.asset.application.AssetHold.Purpose.MOVE).isEmpty()
                        && h.holds(List.of(asset), com.pointregister.asset.application.AssetHold.Purpose.DISPOSE).isEmpty())));
    }
}
