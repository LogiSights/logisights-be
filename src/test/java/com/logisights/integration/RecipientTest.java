package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.notification.sms.LogSmsSender;
import com.logisights.parcel.repository.ParcelRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.hasKey;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

/** What the person receiving a parcel can see, is told, and has to prove. */
@QuarkusTest
class RecipientTest extends ApiTestSupport {

    @Inject
    ParcelRepository parcelRepository;

    final List<String> texts = new CopyOnWriteArrayList<>();
    Account sender;
    Account driver;
    Account admin;

    @BeforeEach
    void setUp() {
        sender = account(UserRole.SENDER);
        driver = account(UserRole.DRIVER);
        admin = account(UserRole.ADMIN);
        QuarkusMock.installMockForType(new LogSmsSender() {
            @Override
            public void send(String phone, String message) {
                texts.add(phone + " " + message);
            }
        }, LogSmsSender.class);
    }

    private Booking outForDelivery(UUID pickupPointId) {
        Booking booking = book(sender, pickupPointId);
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, driver.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(200);
        // An admin can send it straight to the door. ParcelLifecycleTest covers the change of drivers.
        as(admin).body("{\"status\":\"OUT_FOR_DELIVERY\"}").patch("/admin/parcels/" + booking.id() + "/status")
                .then().statusCode(200);
        return booking;
    }

    private static String otherThan(String pin) {
        return pin.equals("000000") ? "111111" : "000000";
    }

    private List<String> textsAbout(Booking booking, int expected) {
        for (int i = 0; i < 100 && about(booking).size() < expected; i++) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        assertThat(about(booking)).hasSize(expected);
        return about(booking);
    }

    private List<String> about(Booking booking) {
        return texts.stream().filter(text -> text.contains(booking.trackingId())).toList();
    }

    @Test
    void aRecipientWhoPaysIsToldTheAmountOnceWeHaveTheParcel() {
        var response = as(sender).body("""
                {"recipientName":"Bob Otieno","recipientPhone":"254700111222","destinationAddress":"Moi Avenue",
                 "originCity":"MACHAKOS","city":"MACHAKOS","weightKg":2,"parcelType":"STANDARD",
                 "feePayer":"RECIPIENT","goodsAmountKes":1500}
                """).post("/parcels").then().statusCode(201).extract();
        Booking booking = new Booking(response.path("id"), response.path("trackingId"));
        assign(admin, booking, driver.id()).statusCode(200);
        assertThat(about(booking)).isEmpty();
        drive(driver, booking, "COLLECTED").statusCode(200);
        assertThat(textsAbout(booking, 1).getFirst()).contains("Have Ksh 1,800 ready");
        given().get("/public/track/" + booking.trackingId()).then().statusCode(200)
                .body("$", not(hasKey("toCollectKes")));
    }

    @Test
    void anyoneWithTheTrackingIdSeesProgressAndNothingPersonal() {
        Booking booking = outForDelivery(null);

        String body = given().get("/public/track/" + booking.trackingId().toLowerCase()).then().statusCode(200)
                .body("status", equalTo("OUT_FOR_DELIVERY"))
                .body("city", equalTo("MOMBASA"))
                .body("updates.status", contains("PENDING", "COLLECTED", "OUT_FOR_DELIVERY"))
                .extract().asString();
        Set<String> fields = given().get("/public/track/" + booking.trackingId()).then()
                .extract().jsonPath().getMap("$").keySet().stream().map(Object::toString)
                .collect(Collectors.toSet());

        assertThat(fields).containsExactlyInAnyOrder(
                "trackingId", "status", "originCity", "city", "toPickupPoint",
                "estimatedFrom", "estimatedTo", "updates");
        assertThat(body).doesNotContain("Bob", "254700111222", "bob@example.com", "Moi Avenue", "by driver",
                pinOf(sender, booking));
        given().get("/public/track/LGS-NOPE00").then().statusCode(404);
    }

    @Test
    void lookupsAreLimitedForEachVisitor() {
        for (int i = 0; i < 30; i++) {
            given().header("X-Forwarded-For", "203.0.113.7").get("/public/track/LGS-NOPE00").then().statusCode(404);
        }
        // A new minute may have started part way through, so allow for one reset.
        int status = 404;
        for (int i = 0; i < 31 && status == 404; i++) {
            status = given().header("X-Forwarded-For", "203.0.113.7").get("/public/track/LGS-NOPE00").statusCode();
        }
        assertThat(status).isEqualTo(429);
        given().header("X-Forwarded-For", "203.0.113.8").get("/public/track/LGS-NOPE00").then().statusCode(404);
    }

    @Test
    void onlyTheSenderCanReadThePin() {
        Booking booking = outForDelivery(null);
        String path = "/parcels/" + booking.trackingId();
        String pin = pinOf(sender, booking);

        assertThat(pin).matches("\\d{6}");
        as(driver).get(path + "/pin").then().statusCode(403);
        as(admin).get(path + "/pin").then().statusCode(403);
        as(account(UserRole.SENDER)).get(path + "/pin").then().statusCode(404);
        as(driver).get("/driver/tasks").then().statusCode(200).body(not(containsString(pin)));
        as(driver).get(path).then().statusCode(200).body(not(containsString(pin)));
    }

    @Test
    void wrongPinsAreCountedAndThenLocked() {
        Booking booking = outForDelivery(null);
        String pin = pinOf(sender, booking);

        drive(driver, booking, "DELIVERED").statusCode(400).body("message", containsString("Ask the recipient"));
        deliver(driver, booking, otherThan(pin)).statusCode(400).body("message", containsString("4 tries left"));
        deliver(driver, booking, otherThan(pin)).statusCode(400);
        deliver(driver, booking, otherThan(pin)).statusCode(400);
        deliver(driver, booking, otherThan(pin)).statusCode(400).body("message", containsString("1 try left"));
        deliver(driver, booking, otherThan(pin)).statusCode(429).body("message", containsString("15 minutes"));
        deliver(driver, booking, pin).statusCode(429);
        as(sender).get("/parcels/" + booking.trackingId()).then().body("status", equalTo("OUT_FOR_DELIVERY"));

        QuarkusTransaction.requiringNew().run(() ->
                parcelRepository.findById(UUID.fromString(booking.id())).pinLockedUntil = Instant.now().minusSeconds(1));
        deliver(driver, booking, pin).statusCode(200).body("status", equalTo("DELIVERED"));
    }

    @Test
    void theAgentNeedsThePinToo() {
        Account agent = account(UserRole.PICKUP);
        Booking booking = outForDelivery(pickupPoint(ParcelCity.MOMBASA, agent.id()));
        shelf(agent, booking, "CHECK_IN").statusCode(200);
        String pin = pinOf(sender, booking);

        shelf(agent, booking, "CHECK_OUT").statusCode(400);
        handOver(agent, booking, otherThan(pin)).statusCode(400).body("message", containsString("4 tries left"));
        handOver(agent, booking, otherThan(pin)).statusCode(400).body("message", containsString("3 tries left"));
        as(agent).get("/pickup/inventory").then().body("trackingId", contains(booking.trackingId()));
        handOver(agent, booking, pin).statusCode(200);

        List<String> sent = textsAbout(booking, 3);
        assertThat(sent.stream().filter(text -> text.contains("is ready at Point "))).hasSize(1);
        assertThat(sent).noneMatch(text -> text.contains("out for delivery"));
    }

    @Test
    void anAdminCanDeliverWithoutThePinButMustSayWhy() {
        Booking booking = outForDelivery(null);
        String path = "/admin/parcels/" + booking.id() + "/status";

        as(admin).body("{\"status\":\"DELIVERED\"}").patch(path).then().statusCode(400);
        as(admin).body("{\"status\":\"DELIVERED\",\"note\":\"Recipient lost the PIN, ID checked\"}").patch(path)
                .then().statusCode(200).body("status", equalTo("DELIVERED"));
    }

    @Test
    void theRecipientIsToldOnlyOnceTheParcelIsPaidFor() {
        Booking unpaid = book(sender, null);
        Booking booking = outForDelivery(null);
        String pin = pinOf(sender, booking);
        assertThat(textsAbout(booking, 2)).allSatisfy(text -> assertThat(text)
                .startsWith("254700111222 LogiSight: ").contains(pin, "/track/" + booking.trackingId()));

        deliver(driver, booking, pin).statusCode(200);
        assertThat(textsAbout(booking, 3)).filteredOn(text -> text.contains("was delivered"))
                .singleElement().satisfies(text -> assertThat(text).doesNotContain(pin));
        assertThat(about(unpaid)).isEmpty();
    }

    @Test
    void bookingNeedsAPhoneNumberThatCanGetAnSms() {
        as(sender).body("""
                {"recipientName":"Bob","recipientPhone":"0700111222","destinationAddress":"Moi Avenue",
                 "originCity":"NAIROBI","city":"MOMBASA","weightKg":2,"parcelType":"STANDARD"}
                """).post("/parcels").then().statusCode(400);
    }
}
