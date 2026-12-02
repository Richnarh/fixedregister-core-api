package com.pointregister;

import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Fleet and Transport pack's features, end to end (Phase 9): drivers and their licences; the fuel log, its odometer
 * also the vehicle's meter reading, consumption between full fills; trips (one at a time, no expired licence); an
 * accident report with its damage report and the managers told; tracker positions on the map; the summary; the
 * features off for an organisation without the pack; and branch reach.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FleetFlowTest extends FlowTestSupport {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        configure(registry, "asset_fleet_flow");
    }

    Member owner;
    Member officer;
    Member elsewhere;
    String head;
    String north;
    String car;
    String bus;
    String driver;
    String expiredDriver;
    String trip;

    @Test
    @Order(1)
    void aFleetOrganisationWithVehiclesAndDrivers() {
        owner = signUp("Fleet Flow Transport", "owner@fleetflow.test");
        head = owner.homeBranchId();
        String org = ok(api.get("/organisation", owner.token())).data().path("id").asString();
        TestDatabases.exec(dbUrl, "INSERT INTO sector_pilot (id, organisation_id, sector_code) VALUES (gen_random_uuid(), '" + org + "', 'FLEET')");
        ok(api.post("/organisation/sectors", owner.token(), Map.of("sectorCodes", List.of("FLEET"))));
        north = id(ok(api.post("/branches", owner.token(), Map.of("name", "North depot", "type", "DEPOT", "parentId", head))));
        officer = invite(owner, "officer@fleetflow.test", "FIELD_OFFICER", head, List.of(head));
        elsewhere = invite(owner, "north@fleetflow.test", "FIELD_OFFICER", north, List.of(north));
        car = asset(owner, category(owner, "FLEET", "CARS"), head, "Toyota Corolla", "185000", "2025-02-01", 96,
                Map.of("registration_number", "GR 4521-25", "tracker_id", "TRK-001")).path("id").asString();
        bus = asset(owner, category(owner, "FLEET", "BUSES"), head, "Toyota Coaster", "620000", "2024-06-01", 96,
                Map.of("registration_number", "GT 7710-24")).path("id").asString();
        JsonNode d = ok(api.post("/fleet/drivers", owner.token(), Map.of("fullName", "Kwaku Mensah", "branchId", head, "licenceNumber", "DL-123456",
                "licenceClasses", List.of("b", "C"), "licenceExpiry", LocalDate.now().plusDays(10).toString(), "phone", "+233244000111"))).data();
        driver = d.path("id").asString();
        assertThat(d.path("licenceState").asString()).isEqualTo("EXPIRING");
        assertThat(d.path("licenceClasses").toString()).isEqualTo("[\"B\",\"C\"]");
        long dv = ok(api.patch("/fleet/drivers/" + driver, owner.token(), map("version", d.path("version").asLong(),
                "medicalExpiry", LocalDate.now().plusYears(1).toString()))).data().path("version").asLong();
        assertThat(ok(api.patch("/fleet/drivers/" + driver, owner.token(), map("version", dv, "clearMedicalExpiry", true))).data()
                .path("medicalExpiry").asString("")).isEmpty();
        expiredDriver = id(ok(api.post("/fleet/drivers", owner.token(), Map.of("fullName", "Ama Boateng", "branchId", head,
                "licenceNumber", "DL-999", "licenceExpiry", LocalDate.now().minusDays(3).toString()))));
        assertThat(api.post("/fleet/drivers", owner.token(), Map.of("fullName", "Copy", "branchId", head, "licenceNumber", "dl-123456",
                "licenceExpiry", "2030-01-01")).error()).isEqualTo("LICENCE_TAKEN");
        assertThat(api.post("/fleet/drivers", owner.token(), Map.of("fullName", "Bad", "branchId", head, "licenceNumber", "DL-7",
                "licenceClasses", List.of("Z"), "licenceExpiry", "2030-01-01")).error()).isEqualTo("LICENCE_CLASS_INVALID");
        // a field officer may log, not manage drivers
        assertThat(api.post("/fleet/drivers", officer.token(), Map.of("fullName", "X", "branchId", head, "licenceNumber", "DL-8",
                "licenceExpiry", "2030-01-01")).status()).isEqualTo(403);
    }

    @Test
    @Order(2)
    void theFuelLogAndItsOdometer() {
        OffsetDateTime now = OffsetDateTime.now();
        ok(api.post("/fleet/fuel", officer.token(), map("assetId", car, "driverId", driver, "filledAt", now.minusDays(5).toString(), "litres", 40,
                "amount", 560, "odometerKm", 10000, "fullTank", true, "fuelType", "PETROL", "payment", "MOBILE_MONEY", "station", "Goil Tema")));
        ok(api.post("/fleet/fuel", officer.token(), map("assetId", car, "filledAt", now.minusDays(3).toString(), "litres", 20, "amount", 280,
                "fullTank", false)));
        JsonNode last = ok(api.post("/fleet/fuel", officer.token(), map("assetId", car, "filledAt", now.minusDays(1).toString(), "litres", 12,
                "amount", 168, "odometerKm", 10400, "fullTank", true))).data();
        assertThat(last.path("pricePerLitre").decimalValue()).isEqualByComparingTo("14.00");
        // the odometer does not go back
        assertThat(api.post("/fleet/fuel", officer.token(), map("assetId", car, "litres", 10, "amount", 140, "odometerKm", 9000)).error())
                .isEqualTo("ODOMETER_BACKWARDS");
        assertThat(api.post("/fleet/fuel", officer.token(), map("assetId", car, "litres", 0, "amount", 0)).error()).isEqualTo("LITRES_INVALID");
        // the fill's odometer is the car's meter reading too (the pack's plans by kilometres follow it)
        JsonNode readings = ok(api.get("/assets/" + car + "/meter-readings?fieldKey=odometer_km", owner.token())).data().path("pageResult");
        assertThat(readings.toString()).contains("10400");
        assertThat(ok(api.get("/fleet/fuel?assetId=" + car, owner.token())).data().path("count").asLong()).isEqualTo(3);
        assertThat(ok(api.get("/fleet/fuel?driverId=" + driver, owner.token())).data().path("count").asLong()).isEqualTo(1);
    }

    @Test
    @Order(3)
    void tripsOneAtATimeAndNotWithAnExpiredLicence() {
        JsonNode t = ok(api.post("/fleet/trips", officer.token(), map("assetId", car, "driverId", driver, "purpose", "Deliveries to Kumasi",
                "origin", "Tema", "destination", "Kumasi", "startOdometer", 10400))).data();
        trip = t.path("id").asString();
        assertThat(t.path("status").asString()).isEqualTo("OPEN");
        assertThat(api.post("/fleet/trips", officer.token(), map("assetId", car, "purpose", "Again")).error()).isEqualTo("TRIP_OPEN");
        assertThat(api.post("/fleet/trips", officer.token(), map("assetId", bus, "driverId", driver, "purpose", "Same driver")).error())
                .isEqualTo("TRIP_OPEN");
        assertThat(api.post("/fleet/trips", officer.token(), map("assetId", bus, "driverId", expiredDriver, "purpose", "School run")).error())
                .isEqualTo("LICENCE_EXPIRED");
        assertThat(api.post("/fleet/trips/" + trip + "/end", officer.token(), map("version", t.path("version").asLong(), "endOdometer", 10300))
                .error()).isEqualTo("ODOMETER_BACKWARDS");
        JsonNode ended = ok(api.post("/fleet/trips/" + trip + "/end", officer.token(), map("version", t.path("version").asLong(), "endOdometer", 10520,
                "note", "All delivered"))).data();
        assertThat(ended.path("status").asString()).isEqualTo("CLOSED");
        assertThat(ended.path("distanceKm").decimalValue()).isEqualByComparingTo("120");
        assertThat(api.post("/fleet/trips/" + trip + "/end", officer.token(), map("version", ended.path("version").asLong())).error())
                .isEqualTo("TRIP_NOT_OPEN");
        // the bus goes and comes back without its odometer; a cancelled trip
        JsonNode busTrip = ok(api.post("/fleet/trips", officer.token(), map("assetId", bus, "purpose", "Staff transport"))).data();
        ok(api.post("/fleet/trips/" + busTrip.path("id").asString() + "/cancel", officer.token(), map("version", busTrip.path("version").asLong(),
                "note", "Rained off")));
    }

    @Test
    @Order(4)
    void anAccidentFilesADamageReportAndTellsTheManagers() {
        JsonNode x = ok(api.post("/fleet/accidents", officer.token(), map("assetId", car, "driverId", driver, "location", "Accra-Tema Motorway, toll booth",
                "description", "Rear-ended in slow traffic", "severity", "MODERATE", "costEstimate", 4500, "injuries", false,
                "policeStation", "Tema Community 1", "policeReportNumber", "TMA/ACC/221", "thirdPartyName", "Yaw Ofori",
                "thirdPartyVehicle", "GW 1188-22", "thirdPartyInsurer", "SIC", "mediaIds", List.of(photo(officer))))).data();
        assertThat(x.path("number").asString()).startsWith("ACC-");
        assertThat(x.path("damageReportId").asString()).isNotBlank();
        assertThat(x.path("severity").asString()).isEqualTo("MODERATE");
        assertThat(x.path("costEstimate").decimalValue()).isEqualByComparingTo("4500");
        assertThat(ok(api.get("/fleet/accidents?driverId=" + driver, owner.token())).data().path("count").asLong()).isEqualTo(1);
        assertThat(ok(api.get("/assets/" + car + "/damage-reports", owner.token())).data().toString()).contains("Rear-ended in slow traffic");
        assertThat(ok(api.get("/notifications", owner.token())).data().toString()).contains("Accident");
        JsonNode claimed = ok(api.patch("/fleet/accidents/" + x.path("id").asString(), owner.token(), map("version", x.path("version").asLong(),
                "claimStatus", "FILED", "claimNumber", "SIC-MTR-2026-55", "claimAmount", 4200))).data();
        assertThat(claimed.path("claimStatus").asString()).isEqualTo("FILED");
        JsonNode cleared = ok(api.patch("/fleet/accidents/" + x.path("id").asString(), owner.token(), map("version", claimed.path("version").asLong(),
                "clearClaimAmount", true))).data();
        assertThat(cleared.path("claimAmount").asString("")).isEmpty();
        assertThat(cleared.path("claimNumber").asString()).isEqualTo("SIC-MTR-2026-55");
        assertThat(ok(api.get("/fleet/accidents?sector=FLEET", owner.token())).data().path("count").asLong()).isEqualTo(1);
        assertThat(ok(api.get("/fleet/accidents?sector=GENERAL_BUSINESS", owner.token())).data().path("count").asLong()).isZero();
        assertThat(api.post("/fleet/accidents", officer.token(), map("assetId", car, "location", "Yard", "description", "x")).error())
                .isEqualTo("SEVERITY_REQUIRED");
    }

    @Test
    @Order(5)
    void trackerPositionsGoOnTheMap() {
        JsonNode r = ok(api.post("/fleet/tracker-positions", owner.token(), List.of(Map.of("trackerId", "trk-001", "lat", 5.6037, "lng", -0.187),
                Map.of("trackerId", "NOPE", "lat", 5.6, "lng", -0.2)))).data();
        assertThat(r.path("placed").asInt()).isEqualTo(1);
        assertThat(r.path("unknownTrackers").toString()).contains("NOPE");
        assertThat(ok(api.get("/assets/" + car + "/position", owner.token())).data().path("lat").decimalValue()).isEqualByComparingTo("5.6037");
    }

    @Test
    @Order(6)
    void theSummaryTheGateAndReach() {
        JsonNode s = ok(api.get("/fleet/summary", owner.token())).data();
        assertThat(s.path("currency").asString()).isEqualTo("GHS");
        assertThat(s.path("litres").decimalValue()).isEqualByComparingTo("72");
        assertThat(s.path("distanceKm").decimalValue()).isEqualByComparingTo("120");
        assertThat(s.path("trips").asInt()).isEqualTo(1);
        assertThat(s.path("accidents").asInt()).isEqualTo(1);
        assertThat(s.path("licencesDue").size()).isEqualTo(2);
        JsonNode carLine = null;
        for (JsonNode v : s.path("vehicles")) if (car.equals(v.path("assetId").asString())) carLine = v;
        assertThat(carLine).isNotNull();
        assertThat(carLine.path("kmPerLitre").decimalValue()).isEqualByComparingTo("12.50");
        // an organisation without the pack: the features are not there
        Member plain = signUp("Plain Ltd", "owner@plain.test");
        ok(api.post("/organisation/sectors", plain.token(), Map.of("sectorCodes", List.of("GENERAL_BUSINESS"))));
        assertThat(api.post("/fleet/fuel", plain.token(), map("assetId", car, "litres", 10, "amount", 100)).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/fleet/trips/" + trip, plain.token()).status()).isEqualTo(404);
        assertThat(api.get("/fleet/fuel", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        assertThat(api.get("/fleet/summary", plain.token()).error()).isEqualTo("FEATURE_NOT_ENABLED");
        // an officer of the north depot sees none of the head office's fleet
        assertThat(ok(api.get("/fleet/fuel", elsewhere.token())).data().path("count").asLong()).isZero();
        assertThat(api.get("/fleet/trips/" + trip, elsewhere.token()).status()).isEqualTo(404);
        assertThat(ok(api.get("/fleet/drivers", elsewhere.token())).data().size()).isZero();
    }
}
