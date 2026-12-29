package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
class PredictionTest extends ApiTestSupport {

    Account sender;
    Account admin;

    @BeforeEach
    void accounts() {
        sender = account(UserRole.SENDER);
        admin = account(UserRole.ADMIN);
    }

    private Booking book(String city, double weightKg) {
        var response = as(sender).body("""
                {"recipientName":"Bob Otieno","recipientPhone":"254700111222","destinationAddress":"Moi Avenue",
                 "originCity":"NAIROBI","city":"%s","weightKg":%s,"parcelType":"EXPRESS",
                 "lengthCm":30,"widthCm":20,"heightCm":15}
                """.formatted(city, weightKg)).post("/parcels").then().statusCode(201).extract();
        return new Booking(response.path("id"), response.path("trackingId"));
    }

    private String estimatedFrom(Booking booking) {
        return as(sender).get("/parcels/" + booking.trackingId()).then().statusCode(200).extract().path("estimatedFrom");
    }

    private boolean isFlagged(Booking booking) {
        List<String> flagged = as(admin).get("/admin/flags").then().statusCode(200).extract().path("parcel.trackingId");
        return flagged.contains(booking.trackingId());
    }

    private static boolean soon(BooleanSupplier condition) {
        for (int i = 0; i < 60; i++) {
            if (condition.getAsBoolean()) {
                return true;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return false;
    }

    @Test
    void theEstimateStartsWhenTheParcelIsPaidFor() {
        Booking booking = book("MOMBASA", 2);
        assertThat(estimatedFrom(booking)).isNull();

        payAndSettle(sender, booking, "254712345678");
        assertThat(soon(() -> estimatedFrom(booking) != null)).isTrue();

        var tracking = given().get("/public/track/" + booking.trackingId()).then().statusCode(200).extract();
        Instant from = Instant.parse(tracking.path("estimatedFrom"));
        Instant to = Instant.parse(tracking.path("estimatedTo"));
        assertThat(Duration.between(from, to)).isEqualTo(Duration.ofHours(1));
        assertThat(from).isBetween(Instant.now().plus(Duration.ofMinutes(58)), Instant.now().plus(Duration.ofMinutes(61)));
    }

    @Test
    void unknownRoutesAndFailuresLeaveTheParcelWithoutAnEstimate() throws InterruptedException {
        Booking unknown = book("KISUMU", 2);
        Booking broken = book("MOMBASA", 13);
        payAndSettle(sender, unknown, "254712345678");
        payAndSettle(sender, broken, "254712345678");
        Thread.sleep(500);

        for (Booking booking : List.of(unknown, broken)) {
            as(sender).get("/parcels/" + booking.trackingId()).then().statusCode(200)
                    .body("paid", equalTo(true)).body("estimatedFrom", nullValue());
        }
        assertThat(isFlagged(broken)).isFalse();
    }

    @Test
    void anAdminReviewsUnusualBookings() {
        Booking ordinary = book("MOMBASA", 2);
        Booking unusual = book("MOMBASA", 40);
        assertThat(soon(() -> isFlagged(unusual))).isTrue();
        assertThat(isFlagged(ordinary)).isFalse();

        as(admin).get("/admin/flags").then()
                .body("find { it.parcel.trackingId == '%s' }.reasons".formatted(unusual.trackingId()),
                        contains("Unusually heavy", "2 bookings today"))
                .body("find { it.parcel.trackingId == '%s' }.senderName".formatted(unusual.trackingId()),
                        equalTo("Test sender"));

        as(sender).get("/admin/flags").then().statusCode(403);
        as(admin).post("/admin/flags/" + ordinary.id() + "/clear").then().statusCode(404);
        as(admin).post("/admin/flags/" + unusual.id() + "/clear").then().statusCode(204);
        as(admin).post("/admin/flags/" + unusual.id() + "/clear").then().statusCode(204);
        assertThat(isFlagged(unusual)).isFalse();
        payAndSettle(sender, unusual, "254712345678");
    }

    @Test
    void finishedDeliveriesExportWithoutPersonalData() {
        Account driver = account(UserRole.DRIVER);
        Account agent = account(UserRole.PICKUP);
        Booking booking = book(sender, pickupPoint(ParcelCity.MOMBASA, agent.id()));
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, driver.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(200);
        shelf(agent, booking, "CHECK_IN").statusCode(200);
        handOver(agent, booking, pinOf(sender, booking)).statusCode(200);

        String csv = as(admin).get("/admin/deliveries/export").then().statusCode(200).extract().asString();
        assertThat(csv).startsWith("origin_city,destination_city,").doesNotContain("Bob", "254700", "LGS-", "Moi");
        assertThat(csv.lines().skip(1)).anySatisfy(line -> assertThat(line)
                .matches("NAIROBI,MOMBASA,STANDARD,2\\.00,,,,true,1,\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ,0"));
        as(sender).get("/admin/deliveries/export").then().statusCode(403);
    }

    @Test
    void measurementsMustBePositive() {
        as(sender).body("""
                {"recipientName":"Bob","recipientPhone":"254700111222","destinationAddress":"Moi Avenue",
                 "originCity":"NAIROBI","city":"MOMBASA","weightKg":2,"parcelType":"STANDARD","lengthCm":0}
                """).post("/parcels").then().statusCode(400);
    }
}
