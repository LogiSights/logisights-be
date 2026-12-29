package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
class ParcelLifecycleTest extends ApiTestSupport {

    Account sender;
    Account driver;
    Account admin;

    @BeforeEach
    void accounts() {
        sender = account(UserRole.SENDER);
        driver = account(UserRole.DRIVER);
        admin = account(UserRole.ADMIN);
    }

    private Booking paidAndAssigned(UUID pickupPointId) {
        Booking booking = book(sender, pickupPointId);
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, driver.id()).statusCode(200);
        return booking;
    }

    private Booking paidAndAssignedInNairobi() {
        Booking booking = bookFrom(sender, ParcelCity.NAIROBI);
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, driver.id()).statusCode(200);
        return booking;
    }

    private void earned(Account driver, float total) {
        as(driver).get("/driver/earnings").then().statusCode(200)
                .body("completedDeliveries", equalTo(1))
                .body("deliveredToday", equalTo(1))
                .body("totalEarningsKes", equalTo(total));
    }

    @Test
    void homeDeliveryRunsFromBookingToEarnings() {
        Booking booking = paidAndAssignedInNairobi();
        drive(driver, booking, "COLLECTED").statusCode(200);
        drive(driver, booking, "IN_TRANSIT").statusCode(200);
        drive(driver, booking, "ARRIVED").statusCode(409).body("message", containsString("another city"));
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        deliver(driver, booking, pinOf(sender, booking)).statusCode(200).body("status", equalTo("DELIVERED"));

        as(sender).get("/parcels/" + booking.trackingId() + "/history").then().statusCode(200)
                .body("status", contains("PENDING", "PENDING", "COLLECTED", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED"))
                .body("note", hasItem("Payment confirmed via M-Pesa"));
        earned(driver, 150.00f);

        drive(driver, booking, "IN_TRANSIT").statusCode(409);
    }

    private Booking arrivedInMombasa() {
        Booking booking = paidAndAssigned(null);
        drive(driver, booking, "COLLECTED").statusCode(200);
        drive(driver, booking, "IN_TRANSIT").statusCode(200);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(409).body("message", containsString("arrived first"));
        drive(driver, booking, "ARRIVED").statusCode(200).body("status", equalTo("ARRIVED"));
        return booking;
    }

    @Test
    void aSecondDriverTakesOverInTheDestinationCityAndBothArePaid() {
        Account local = account(UserRole.DRIVER);
        Booking booking = arrivedInMombasa();
        as(driver).get("/driver/tasks").then().body("[0].status", equalTo("ARRIVED")).body("[0].handover", nullValue());
        takeOver(local, booking).statusCode(403);
        as(local).get("/parcels/" + booking.trackingId()).then().statusCode(404);

        assign(admin, booking, local.id()).statusCode(200)
                .body("driverId", equalTo(driver.id().toString()))
                .body("nextDriverId", equalTo(local.id().toString()));
        as(driver).get("/driver/tasks").then().body("[0].handover.taking", equalTo(false))
                .body("[0].handover.phone", equalTo("254712345678"));
        as(local).get("/driver/tasks").then().body("[0].handover.taking", equalTo(true));
        as(admin).queryParam("size", 100).get("/admin/parcels").then()
                .body("items.find { it.parcel.id == '%s' }.nextDriverName".formatted(booking.id()), equalTo("Test driver"));
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(409);
        drive(local, booking, "OUT_FOR_DELIVERY").statusCode(403);
        takeOver(driver, booking).statusCode(403);

        takeOver(local, booking).statusCode(200).body("driverId", equalTo(local.id().toString()))
                .body("nextDriverId", nullValue()).body("handedOver", equalTo(true));
        takeOver(local, booking).statusCode(403);
        earned(driver, 250.00f);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(403);
        assign(admin, booking, driver.id()).statusCode(409);

        drive(local, booking, "OUT_FOR_DELIVERY").statusCode(200);
        deliver(local, booking, pinOf(sender, booking)).statusCode(200);
        earned(driver, 250.00f);
        earned(local, 150.00f);
        as(driver).get("/notifications").then().body("items.title", contains(
                booking.trackingId() + " was handed over", "Hand over " + booking.trackingId(),
                "Collect " + booking.trackingId()));
        as(local).get("/notifications").then().body("items.title", contains("Take over " + booking.trackingId()));
    }

    @Test
    void anAdminCanLetTheFirstDriverFinishTheTrip() {
        Booking booking = arrivedInMombasa();
        assign(admin, booking, driver.id()).statusCode(200).body("handedOver", equalTo(true));
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        deliver(driver, booking, pinOf(sender, booking)).statusCode(200);
        earned(driver, 400.00f);
    }

    @Test
    void aFailedHandoverCanStartAgain() {
        Account local = account(UserRole.DRIVER);
        Booking booking = arrivedInMombasa();
        assign(admin, booking, local.id()).statusCode(200);
        drive(driver, booking, "FAILED").statusCode(200).body("nextDriverId", nullValue());
        takeOver(local, booking).statusCode(403);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(409);
        drive(driver, booking, "IN_TRANSIT").statusCode(200);
        drive(driver, booking, "ARRIVED").statusCode(200);
        drive(driver, booking, "FAILED").statusCode(200);
    }

    @Test
    void pickupPointDeliveryIsHandedOverByTheAgent() {
        Account agent = account(UserRole.PICKUP);
        Account otherAgent = account(UserRole.PICKUP);
        UUID point = pickupPoint(ParcelCity.MOMBASA, agent.id());
        pickupPoint(ParcelCity.MOMBASA, otherAgent.id());
        Booking booking = paidAndAssigned(point);

        shelf(agent, booking, "CHECK_IN").statusCode(409);
        drive(driver, booking, "COLLECTED").statusCode(200);
        shelf(agent, booking, "CHECK_OUT").statusCode(409);
        drive(driver, booking, "READY_FOR_PICKUP").statusCode(403);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        drive(driver, booking, "DELIVERED").statusCode(409);

        shelf(otherAgent, booking, "CHECK_IN").statusCode(404);
        as(otherAgent).get("/parcels/" + booking.trackingId()).then().statusCode(404);

        shelf(agent, booking, "CHECK_IN").statusCode(200).body("trackingId", equalTo(booking.trackingId()));
        as(agent).get("/pickup/points").then().body("id", contains(point.toString()));
        as(agent).get("/pickup/inventory").then().statusCode(200)
                .body("trackingId", contains(booking.trackingId()))
                .body("recipientName", contains("Bob Otieno"));
        as(otherAgent).get("/pickup/inventory").then().body("$", hasSize(0));
        shelf(agent, booking, "CHECK_IN").statusCode(409);

        handOver(agent, booking, pinOf(sender, booking)).statusCode(200);
        as(sender).get("/parcels/" + booking.trackingId()).then().body("status", equalTo("DELIVERED"));
        as(agent).get("/pickup/summary").then()
                .body("awaitingPickup", equalTo(0))
                .body("checkedInToday", equalTo(1))
                .body("checkedOutToday", equalTo(1));
        as(agent).get("/pickup/activity").then().body("action", contains("CHECK_OUT", "CHECK_IN"));
        earned(driver, 250.00f);
    }

    @Test
    void collectionNeedsPaymentAndADriver() {
        Booking booking = book(sender, null);
        assign(admin, booking, driver.id()).statusCode(409);
        as(admin).body("{\"status\":\"COLLECTED\"}").patch("/admin/parcels/" + booking.id() + "/status")
                .then().statusCode(409).body("message", containsString("not been paid"));

        payAndSettle(sender, booking, "254712345678");
        as(admin).body("{\"status\":\"COLLECTED\"}").patch("/admin/parcels/" + booking.id() + "/status")
                .then().statusCode(409).body("message", containsString("Assign a driver"));
    }

    @Test
    void onlyActiveDriversCanBeAssignedAndOnlyBeforeCollection() {
        Booking booking = paidAndAssigned(null);
        Account replacement = account(UserRole.DRIVER);
        Account suspended = account(UserRole.DRIVER);
        suspend(suspended);

        assign(admin, booking, sender.id()).statusCode(404);
        assign(admin, booking, suspended.id()).statusCode(409);
        assign(admin, booking, replacement.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(403);
        drive(replacement, booking, "COLLECTED").statusCode(200);
        assign(admin, booking, driver.id()).statusCode(409);
    }

    @Test
    void failedDeliveryNeedsAReasonAndCanBeRetried() {
        Booking booking = paidAndAssignedInNairobi();
        drive(driver, booking, "COLLECTED").statusCode(200);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        as(driver).body("{\"status\":\"FAILED\"}").patch("/driver/tasks/" + booking.id() + "/status")
                .then().statusCode(400);
        drive(driver, booking, "FAILED").statusCode(200);
        drive(driver, booking, "DELIVERED").statusCode(409);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
    }

    @Test
    void peopleOnlySeeTheirOwnParcels() {
        Booking booking = book(sender, null);
        String path = "/parcels/" + booking.trackingId();
        as(sender).get(path).then().statusCode(200).body("paid", equalTo(false));
        as(admin).get(path).then().statusCode(200);
        as(account(UserRole.SENDER)).get(path).then().statusCode(404);
        as(driver).get(path).then().statusCode(404);
        as(account(UserRole.PICKUP)).get(path).then().statusCode(404);
        as(driver).get(path + "/history").then().statusCode(404);
        as(sender).get("/parcels").then().body("trackingId", contains(booking.trackingId()));
    }

    @Test
    void bookingChecksThePickupPoint() {
        tryBook(sender, UUID.randomUUID()).statusCode(400);
        tryBook(sender, pickupPoint(ParcelCity.KISUMU, null)).statusCode(400)
                .body("message", containsString("destination city"));
    }

    @Test
    void suspendedUsersLoseAccessStraightAway() {
        as(sender).get("/auth/me").then().statusCode(200).body("role", equalTo("SENDER"));
        suspend(sender);
        as(sender).get("/auth/me").then().statusCode(401);
        as(sender).get("/parcels").then().statusCode(401);
    }

    @Test
    void adminFindsParcelsThatNeedADriver() {
        Booking unpaid = book(sender, null);
        Booking waiting = book(sender, null);
        payAndSettle(sender, waiting, "254712345678");
        Booking assigned = paidAndAssigned(null);

        as(admin).queryParam("needsDriver", true).queryParam("size", 100).get("/admin/parcels").then().statusCode(200)
                .body("items.parcel.trackingId", hasItem(waiting.trackingId()))
                .body("items.parcel.trackingId", not(hasItem(unpaid.trackingId())))
                .body("items.parcel.trackingId", not(hasItem(assigned.trackingId())));
        as(admin).queryParam("status", "PENDING").queryParam("city", "MOMBASA").queryParam("size", 1)
                .get("/admin/parcels").then().statusCode(200).body("items", hasSize(1));
        as(admin).get("/admin/parcels").then().statusCode(200)
                .body("items.driverName", hasItem("Test driver"));

        as(driver).body("{\"available\":true}").patch("/driver/availability")
                .then().statusCode(200).body("available", equalTo(true));
        as(admin).get("/admin/drivers").then().statusCode(200)
                .body("find { it.id == '%s' }.available".formatted(driver.id()), equalTo(true))
                .body("find { it.id == '%s' }.openParcels".formatted(driver.id()), equalTo(1));
        as(sender).get("/admin/parcels").then().statusCode(403);
    }

    @Test
    void adminManagesPickupPoints() {
        Account agent = account(UserRole.PICKUP);
        String body = """
                {"name":"%s","address":"Links Road","city":"MOMBASA","staffUserId":"%s"}
                """;
        String id = as(admin).body(body.formatted("Nyali", agent.id())).post("/admin/pickup-points")
                .then().statusCode(201).body("staffName", equalTo("Test pickup")).extract().path("id");
        as(admin).body(body.formatted("Nyali Centre", agent.id())).put("/admin/pickup-points/" + id)
                .then().statusCode(200).body("name", equalTo("Nyali Centre"));
        as(admin).body(body.formatted("Nyali", driver.id())).post("/admin/pickup-points").then().statusCode(400);
        as(admin).body(body.formatted("Nyali", agent.id())).put("/admin/pickup-points/" + UUID.randomUUID())
                .then().statusCode(404);
        as(admin).get("/admin/pickup-points").then().body("id", hasItem(id));

        book(sender, UUID.fromString(id));
        as(admin).body(body.replace("MOMBASA", "KISUMU").formatted("Nyali", agent.id()))
                .put("/admin/pickup-points/" + id).then().statusCode(409);

        as(sender).queryParam("city", "MOMBASA").get("/pickup-points").then().statusCode(200).body("id", hasItem(id));
        as(sender).queryParam("city", "KISUMU").get("/pickup-points").then().body("id", not(hasItem(id)));
    }

    @Test
    void healthPanelDoesNotCallUnconfiguredServicesHealthy() {
        as(admin).get("/admin/health").then().statusCode(200)
                .body("find { it.name == 'Database' }.status", equalTo("OPERATIONAL"))
                .body("find { it.name == 'M-Pesa payments' }.status", equalTo("DEGRADED"))
                .body("find { it.name == 'Email' }.status", equalTo("NOT_CONFIGURED"));
    }
}
