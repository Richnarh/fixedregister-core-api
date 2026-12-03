package com.pointregister.demo.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.banking.application.BankingService;
import com.pointregister.banking.domain.DataWipe;
import com.pointregister.utils.AppTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * The Banking pilot's own features (Phase 9): an IT estate across its branches (laptops and desktops with their
 * holders, core banking servers, firewalls and switches, phones, printers, ATMs) with hostnames, addresses, operating
 * systems, encryption and the data each holds, a few of them flagged (unencrypted with customer data, out of support, a
 * shared address, no one holding them); its software licences with their seats given to devices and people (one
 * expiring, one expired); and old devices wiped with their certificates. Once (when no seat is given yet).
 */
@Component
@ConditionalOnProperty(name = "pointregister.demo.enabled", havingValue = "true")
class DemoBanking {
    private static final String[] PEOPLE = {"owner", "admin", "manager", "finance", "finance2", "auditor"};

    private final DemoOrganisations orgs;
    private final AssetService assets;
    private final BankingService banking;

    DemoBanking(DemoOrganisations orgs, AssetService assets, BankingService banking) {
        this.orgs = orgs;
        this.assets = assets;
        this.banking = banking;
    }

    void build(String pilotName) {
        DemoContext d = orgs.context(pilotName + " (Banking pilot)", "@banking.pilot.test", 9000L + "BANKING".hashCode());
        if (!orgs.exists(d.email("owner"))) return;
        orgs.load(d, Map.of("north", "BR1", "depot", "DP1"), Map.of());
        if (orgs.has(d, "licence_seat")) return;
        DemoVolume.Counter c = new DemoVolume.Counter(d.name + " banking");
        Random r = d.random;
        Map<String, UUID> leaf = new HashMap<>();
        d.as("owner", () -> d.leaves("BANKING").forEach(x -> leaf.put(x.code(), x.id())));
        List<UUID> branches = new ArrayList<>();
        for (String k : List.of("head", "north", "depot")) if (d.branch.get(k) != null) branches.add(d.branch.get(k));
        String[] codes = {"ACC", "KSI", "TMA"};
        List<UUID> laptops = new ArrayList<>();
        List<UUID> servers = new ArrayList<>();
        d.as("owner", () -> {
            int n = 0;
            // laptops and desktops: most encrypted with a holder; a few unencrypted with customer data, a few with no holder
            for (int i = 0; i < 36; i++) {
                int k = i;
                UUID branch = branches.get(k % branches.size());
                boolean laptop = k % 3 != 0;
                UUID holder = k % 11 == 5 ? null : d.membership(PEOPLE[k % PEOPLE.length]);
                ObjectNode a = attrs("serial_number", (laptop ? "DL-" : "HP-") + (540000 + k * 13), "manufacturer", laptop ? "Dell" : "HP",
                        "model", laptop ? "Latitude 5440" : "ProDesk 600 G6", "hostname", codes[k % 3] + (laptop ? "-LT-" : "-DT-") + String.format("%03d", k + 1),
                        "operating_system", k % 9 == 4 ? "macOS" : "Windows", "data_classification", k % 4 == 0 ? "Internal" : "Customer data",
                        "mac_address", String.format("00:1A:2B:%02X:%02X:%02X", k, k * 3 % 256, k * 7 % 256));
                a.put("encryption", k % 8 != 3);
                a.put("support_expiry", (k % 10 == 7 ? AppTime.today().minusDays(40) : AppTime.today().plusMonths(8 + k % 20)).toString());
                a.put("warranty_expiry", AppTime.today().plusMonths(k % 30 - 6).toString());
                c.run("computer", () -> laptops.add(register(leaf.get("DESKTOPS_LAPTOPS"), branch, holder, laptop ? "Dell Latitude 5440" : "HP ProDesk 600",
                        a, 14000, laptop ? 48 : 60)));
                n++;
            }
            // core banking and branch servers
            String[][] srv = {{"CBS-DB-01", "HPE ProLiant DL380 (core banking database)"}, {"CBS-APP-01", "HPE ProLiant DL360 (core banking application)"},
                    {"CBS-APP-02", "HPE ProLiant DL360 (core banking application)"}, {"AD-DC-01", "Dell PowerEdge R650 (domain controller)"},
                    {"BKP-01", "Synology RackStation (backups)"}, {"KSI-FS-01", "Dell PowerEdge T150 (branch file server)"}};
            for (int i = 0; i < srv.length; i++) {
                int k = i;
                ObjectNode a = attrs("serial_number", "SRV-" + (7100 + k), "hostname", srv[k][0], "ip_address", "10.10.1." + (10 + k),
                        "operating_system", k == 4 ? "Linux" : "Windows", "data_classification", k == 3 ? "Internal" : "Customer data");
                a.put("encryption", k != 5);
                a.put("support_expiry", (k == 5 ? AppTime.today().minusMonths(3) : AppTime.today().plusYears(2)).toString());
                c.run("server", () -> servers.add(register(leaf.get("SERVERS_STORAGE"), branches.getFirst(), null, srv[k][1], a, 95000, 60)));
            }
            // firewalls and switches: one given a server's address by mistake
            for (int i = 0; i < 9; i++) {
                int k = i;
                ObjectNode a = attrs("serial_number", "NET-" + (3300 + k), "hostname", (k % 3 == 0 ? "FW-" : "SW-") + codes[k % 3] + "-0" + (k / 3 + 1),
                        "ip_address", k == 4 ? "10.10.1.10" : "10.10.0." + (2 + k), "operating_system", "Other", "data_classification", "Internal");
                c.run("network device", () -> register(leaf.get("NETWORK_SECURITY"), branches.get(k % branches.size()), null,
                        k % 3 == 0 ? "Fortinet FortiGate 100F" : "Cisco Catalyst 9200 switch", a, k % 3 == 0 ? 38000 : 16000, 60));
            }
            // phones and tablets
            for (int i = 0; i < 14; i++) {
                int k = i;
                ObjectNode a = attrs("serial_number", "IMEI-35" + (1000000 + k * 77), "operating_system", k % 2 == 0 ? "Android" : "iOS",
                        "data_classification", k % 3 == 0 ? "Customer data" : "Internal");
                a.put("encryption", true);
                c.run("phone", () -> register(leaf.get("MOBILE_DEVICES"), branches.get(k % branches.size()), d.membership(PEOPLE[k % PEOPLE.length]),
                        k % 2 == 0 ? "Samsung Galaxy A55" : "iPhone 15", a, 7000, 36));
            }
            // printers and ATMs
            for (int i = 0; i < 8; i++) {
                int k = i;
                ObjectNode a = attrs("serial_number", "PRN-" + (6100 + k), "hostname", codes[k % 3] + "-PRN-0" + (k + 1), "data_classification", "Internal");
                c.run("printer", () -> register(leaf.get("PRINTERS_SCANNERS"), branches.get(k % branches.size()), null, "HP LaserJet M507", a, 6500, 60));
            }
            for (int i = 0; i < 10; i++) {
                int k = i;
                ObjectNode a = attrs("serial_number", "NCR-" + (88000 + k), "manufacturer", "NCR", "model", "SelfServ 84", "atm_terminal_id",
                        "GCSL" + String.format("%04d", k + 1), "ip_address", "10.20.0." + (10 + k), "mac_address", String.format("00:50:56:AA:%02X:%02X", k, k * 5));
                a.put("cash_capacity_notes", 8800);
                a.put("support_expiry", AppTime.today().plusMonths(k == 2 ? -1 : 14).toString());
                c.run("ATM", () -> register(leaf.get("ATMS"), branches.get(k % branches.size()), null, "NCR SelfServ 84 ATM", a, 180000, 96));
            }
        });
        // licences: their seats given to devices and people
        String[][] licences = {{"Microsoft 365 E3", "MS-EA-77812", "60", "200"}, {"Temenos core banking (named users)", "TMN-LIC-2024-09", "40", "500"},
                {"Kaspersky Endpoint Security", "KES-551902", "70", "45"}, {"Oracle Database Enterprise", "ORA-CSI-22871", "4", "12"},
                {"Veeam Backup", "VEEAM-11937", "10", "-20"}, {"Adobe Acrobat Pro", "ADB-VIP-4418", "12", "120"},
                {"Fortinet FortiCare", "FC-33-0981", "3", "300"}, {"Bloomberg Terminal", "BBG-ACC-7719", "2", "25"}};
        d.as("owner", () -> {
            List<UUID> people = Arrays.stream(PEOPLE).map(d::membership).toList();
            for (String[] l : licences) {
                int seats = Integer.parseInt(l[2]);
                int days = Integer.parseInt(l[3]);
                c.run("licence", () -> {
                    ObjectNode a = attrs("licence_key", l[1]);
                    a.put("licence_seats", seats);
                    a.put("licence_expiry", AppTime.today().plusDays(days).toString());
                    UUID licence = register(leaf.get("SOFTWARE"), branches.getFirst(), null, l[0], a, 2500L * seats, 12);
                    boolean perPerson = l[0].contains("named users") || l[0].contains("Bloomberg") || l[0].contains("Adobe");
                    List<UUID> devices = l[0].contains("Oracle") || l[0].contains("Veeam") ? servers : laptops;
                    int give = Math.max(1, (int) Math.round(seats * (0.6 + r.nextDouble() * 0.4)));
                    for (int i = 0; i < give; i++) {
                        int k = i;
                        if (perPerson) {
                            if (k >= people.size()) break;
                            c.run("seat", () -> banking.assignSeat(licence, new BankingService.SeatIn(null, people.get(k), null)));
                        } else {
                            if (k >= devices.size()) break;
                            c.run("seat", () -> banking.assignSeat(licence, new BankingService.SeatIn(devices.get(k), null, null)));
                        }
                    }
                });
            }
            // old laptops wiped before they go: overwritten, or the drive shredded
            for (int i = 0; i < Math.min(8, laptops.size()); i++) {
                UUID asset = laptops.get(laptops.size() - 1 - i);
                int k = i;
                c.run("data wipe", () -> banking.recordWipe(new BankingService.WipeIn(asset, AppTime.today().minusDays(5 + k * 11),
                        k % 3 == 0 ? DataWipe.Method.DESTROY : k % 3 == 1 ? DataWipe.Method.PURGE : DataWipe.Method.CLEAR, null,
                        k % 3 == 0 ? "Industrial shredder (Accra e-waste partner)" : "Blancco Drive Eraser 7", "SSD-" + (90000 + k),
                        "Kwabena Asare (IT)", k % 2 == 0 ? "Esi Boateng (Internal Audit)" : null, true, null, List.of(d.document("Wipe report " + (k + 1))))));
            }
        });
        c.report();
    }

    private UUID register(UUID category, UUID branch, UUID holder, String name, ObjectNode attrs, long cost, int life) {
        LocalDate bought = AppTime.today().minusMonths(6 + Math.abs(name.hashCode()) % 40);
        return assets.create(new AssetService.NewAsset(category, branch, null, holder, null, null, name, "IT estate", Asset.Status.IN_USE,
                Asset.Condition.GOOD, Asset.Condition.GOOD, bought, BigDecimal.valueOf(cost), "GHS", "Telefonika", "INV-IT-" + Math.abs(name.hashCode() % 9999),
                bought, life, attrs)).id();
    }

    private static ObjectNode attrs(String... kv) {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) o.put(kv[i], kv[i + 1]);
        return o;
    }
}
