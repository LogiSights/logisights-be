package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.dispatch.DispatchService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

/** Parcels stay within Eldoret, where no other test has drivers. Two kilograms there cost Ksh 300. */
@QuarkusTest
class CashOnDeliveryTest extends ApiTestSupport {

    @Inject
    DispatchService dispatchService;

    Account sender;
    Account driver;
    Account admin;

    @BeforeEach
    void accounts() {
        sender = account(UserRole.SENDER);
        driver = account(UserRole.DRIVER);
        admin = account(UserRole.ADMIN);
    }

    @AfterEach
    void everyoneGoesHome() {
        QuarkusTransaction.requiringNew().run(() -> userRepository.update("available = false where available = true"));
    }

    private ValidatableResponse tryBook(String feePayer, String goods, UUID point) {
        return as(sender).body("""
                {"recipientName":"Bob Otieno","recipientPhone":"254700111222","destinationAddress":"Oloo Street",
                 "originCity":"ELDORET","city":"ELDORET","weightKg":2,"parcelType":"STANDARD",
                 "feePayer":"%s","goodsAmountKes":%s,"pickupPointId":%s}
                """.formatted(feePayer, goods, point == null ? "null" : "\"" + point + "\"")).post("/parcels").then();
    }

    private Booking book(String feePayer, String goods, UUID point) {
        var response = tryBook(feePayer, goods, point).statusCode(201).extract();
        return new Booking(response.path("id"), response.path("trackingId"));
    }

    private Booking outForDelivery(String feePayer, String goods) {
        Booking booking = book(feePayer, goods, null);
        if (feePayer.equals("SENDER")) {
            assertThat(payAndSettle(sender, booking, "254712345678")).isEqualTo("SUCCESS");
        }
        assign(admin, booking, driver.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(200);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        return booking;
    }

    private ValidatableResponse deliverForCash(Account by, Booking booking, String pin) {
        return as(by).body("{\"status\":\"DELIVERED\",\"pin\":\"%s\",\"cashReceived\":true}".formatted(pin))
                .patch("/driver/tasks/" + booking.id() + "/status").then();
    }

    private ValidatableResponse askRecipient(Account by, Booking booking, String phone) {
        String number = phone == null ? "null" : "\"" + phone + "\"";
        return as(by).body("{\"trackingId\":\"%s\",\"phone\":%s}".formatted(booking.trackingId(), number))
                .post("/payments/mpesa/collect").then();
    }

    private String settled(Account by, String paymentId) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            String status = as(by).get("/payments/mpesa/" + paymentId).then().statusCode(200).extract().path("status");
            if (!status.equals("PENDING")) {
                return status;
            }
            Thread.sleep(50);
        }
        return "PENDING";
    }

    private ValidatableResponse handIn(Account holder, int amount) {
        return as(admin).body("{\"userId\":\"%s\",\"amountKes\":%d}".formatted(holder.id(), amount))
                .post("/admin/cash/hand-ins").then();
    }

    private ValidatableResponse payOut(int amount, String reference) {
        return as(admin).body("{\"senderId\":\"%s\",\"amountKes\":%d,\"reference\":\"%s\"}"
                .formatted(sender.id(), amount, reference)).post("/admin/cash/payouts").then();
    }

    private void assertHeld(int amount) {
        as(driver).get("/driver/earnings").then().statusCode(200).body("cashHeldKes.toInteger()", equalTo(amount));
    }

    private void assertOwed(int ready, int waiting, int paidOut) {
        as(sender).get("/cash/owed").then().statusCode(200).body("readyKes.toInteger()", equalTo(ready))
                .body("waitingKes.toInteger()", equalTo(waiting)).body("paidOutKes.toInteger()", equalTo(paidOut));
    }

    @Test
    void theRecipientPaysInCashAndTheMoneyReachesTheSender() {
        Booking booking = outForDelivery("RECIPIENT", "1500");
        String pin = pinOf(sender, booking);
        as(sender).get("/parcels/" + booking.trackingId()).then()
                .body("paid", equalTo(false)).body("toCollectKes.toInteger()", equalTo(1800));

        deliver(driver, booking, pin).statusCode(409).body("message", containsString("Collect Ksh 1,800"));
        deliverForCash(driver, booking, pin).statusCode(200).body("status", equalTo("DELIVERED"))
                .body("paid", equalTo(true)).body("toCollectKes.toInteger()", equalTo(0));
        assertHeld(1800);
        assertOwed(0, 1500, 0);

        payOut(1500, "QWE123").statusCode(409);
        handIn(driver, 1700).statusCode(409).body("message", containsString("Ksh 1,800"));
        handIn(driver, 1800).statusCode(200);
        handIn(driver, 1800).statusCode(409);
        assertHeld(0);
        assertOwed(1500, 0, 0);

        payOut(1500, " ").statusCode(400);
        payOut(1500, "QWE123").statusCode(200);
        payOut(1500, "QWE123").statusCode(409);
        assertOwed(0, 0, 1500);
        as(sender).get("/notifications").then().body("items.title", hasItem("We sent you Ksh 1,500"));
    }

    @Test
    void aWrongPinRecordsNoCash() {
        Booking booking = outForDelivery("SENDER", "700");
        String wrong = pinOf(sender, booking).equals("000000") ? "111111" : "000000";
        deliverForCash(driver, booking, wrong).statusCode(greaterThanOrEqualTo(400));
        assertHeld(0);
        as(sender).get("/parcels/" + booking.trackingId()).then().body("toCollectKes.toInteger()", equalTo(700));
    }

    @Test
    void theRecipientCanPayByMpesaInstead() throws InterruptedException {
        Booking booking = outForDelivery("SENDER", "700");
        askRecipient(account(UserRole.DRIVER), booking, null).statusCode(404);

        String declined = askRecipient(driver, booking, "254712340000").statusCode(200)
                .body("amountKes.toInteger()", equalTo(700)).extract().path("id");
        as(sender).get("/payments/mpesa/" + declined).then().statusCode(404);
        assertThat(settled(driver, declined)).isEqualTo("FAILED");

        String paid = askRecipient(driver, booking, null).statusCode(200).extract().path("id");
        assertThat(settled(driver, paid)).isEqualTo("SUCCESS");
        askRecipient(driver, booking, null).statusCode(409);

        String pin = pinOf(sender, booking);
        deliverForCash(driver, booking, pin).statusCode(409).body("message", containsString("already paid by M-Pesa"));
        deliver(driver, booking, pin).statusCode(200);
        assertHeld(0);
        assertOwed(700, 0, 0);
    }

    @Test
    void aPickupAgentCollectsToo() {
        Account agent = account(UserRole.PICKUP);
        Booking booking = book("RECIPIENT", "null", pickupPoint(ParcelCity.ELDORET, agent.id()));
        assign(admin, booking, driver.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(200);
        shelf(agent, booking, "CHECK_IN").statusCode(200);
        as(agent).get("/pickup/inventory").then().body("[0].toCollectKes.toInteger()", equalTo(300));

        String pin = pinOf(sender, booking);
        handOver(agent, booking, pin).statusCode(409);
        as(agent).body("{\"trackingId\":\"%s\",\"action\":\"CHECK_OUT\",\"pin\":\"%s\",\"cashReceived\":true}"
                .formatted(booking.trackingId(), pin)).post("/pickup/activity").then().statusCode(200);
        as(agent).get("/pickup/summary").then().body("cashHeldKes.toInteger()", equalTo(300));
        as(admin).get("/admin/cash").then().statusCode(200)
                .body("holders.find { it.userId == '%s' }.parcels".formatted(agent.id()), equalTo(1));
        handIn(agent, 300).statusCode(200);
        assertOwed(0, 0, 0);
    }

    @Test
    void anAdminCannotSkipTheMoney() {
        Booking booking = outForDelivery("SENDER", "700");
        String path = "/admin/parcels/" + booking.id() + "/status";
        as(admin).body("{\"status\":\"DELIVERED\",\"note\":\"lost phone\"}").patch(path).then().statusCode(409);
        as(admin).body("{\"status\":\"DELIVERED\",\"note\":\"lost phone\",\"cashReceived\":true}").patch(path)
                .then().statusCode(200);
        assertHeld(700);
    }

    @Test
    void bookingsAreChecked() {
        tryBook("SENDER", "0", null).statusCode(400);
        tryBook("SENDER", "10.5", null).statusCode(400);
        tryBook("SENDER", "100001", null).statusCode(400);
        pay(sender, book("RECIPIENT", "null", null), "254712345678").statusCode(409);
        as(driver).get("/admin/cash").then().statusCode(403);
        as(driver).get("/cash/owed").then().statusCode(403);
    }

    @Test
    void aDriverAtTheCashLimitGetsNoMoreCashParcels() {
        Booking large = book("RECIPIENT", "19900", null);
        assign(admin, large, driver.id()).statusCode(200);
        as(admin).body("{\"city\":\"ELDORET\"}").patch("/admin/drivers/" + driver.id() + "/city").then().statusCode(200);
        as(driver).body("{\"available\":true}").patch("/driver/availability").then().statusCode(200);

        Booking cash = book("RECIPIENT", "null", null);
        dispatchService.assignWaitingNow();
        as(admin).get("/parcels/" + cash.trackingId()).then().body("driverId", nullValue());

        // A parcel without cash still goes to them, although the cash parcel has waited longer.
        Booking paid = book("SENDER", "null", null);
        assertThat(payAndSettle(sender, paid, "254712345678")).isEqualTo("SUCCESS");
        dispatchService.assignWaitingNow();
        as(admin).get("/parcels/" + paid.trackingId()).then().body("driverId", equalTo(driver.id().toString()));
    }
}
