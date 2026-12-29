package com.logisights.integration;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.auth.service.JwtService;
import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.pickup.entity.PickupPointEntity;
import com.logisights.pickup.repository.PickupPointRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;

import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.fail;

/** Accounts, pickup points and request helpers shared by the HTTP tests. */
abstract class ApiTestSupport {

    @Inject
    UserRepository userRepository;
    @Inject
    PickupPointRepository pickupPointRepository;
    @Inject
    JwtService jwtService;

    record Account(UUID id, String token) {
    }

    record Booking(String id, String trackingId) {
    }

    Account account(UserRole role) {
        return QuarkusTransaction.requiringNew().call(() -> {
            UserEntity user = new UserEntity();
            user.name = "Test " + role.name().toLowerCase();
            user.email = UUID.randomUUID() + "@example.com";
            user.phone = "254712345678";
            user.passwordHash = "unused";
            user.role = role;
            userRepository.persist(user);
            return new Account(user.id, jwtService.issue(user));
        });
    }

    void suspend(Account account) {
        QuarkusTransaction.requiringNew().run(() ->
                userRepository.findById(account.id()).status = UserStatus.SUSPENDED);
    }

    UUID pickupPoint(ParcelCity city, UUID staffUserId) {
        return QuarkusTransaction.requiringNew().call(() -> {
            PickupPointEntity point = new PickupPointEntity();
            point.name = "Point " + UUID.randomUUID();
            point.address = "Moi Avenue";
            point.city = city;
            point.staffUserId = staffUserId;
            pickupPointRepository.persist(point);
            return point.id;
        });
    }

    RequestSpecification as(Account account) {
        return given().contentType(ContentType.JSON).auth().oauth2(account.token());
    }

    ValidatableResponse tryBook(Account sender, UUID pickupPointId) {
        String point = pickupPointId == null ? "null" : "\"" + pickupPointId + "\"";
        return as(sender).body("""
                {"recipientName":"Bob Otieno","recipientPhone":"254700111222","recipientEmail":"bob@example.com",
                 "destinationAddress":"Moi Avenue","originCity":"NAIROBI","city":"MOMBASA","weightKg":2,
                 "parcelType":"STANDARD","pickupPointId":%s}
                """.formatted(point)).post("/parcels").then();
    }

    Booking bookFrom(Account sender, ParcelCity origin) {
        var response = as(sender).body("""
                {"recipientName":"Bob Otieno","recipientPhone":"254700111222","destinationAddress":"Moi Avenue",
                 "originCity":"%s","city":"NAIROBI","weightKg":2,"parcelType":"STANDARD"}
                """.formatted(origin)).post("/parcels").then().statusCode(201).extract();
        return new Booking(response.path("id"), response.path("trackingId"));
    }

    Booking book(Account sender, UUID pickupPointId) {
        var response = tryBook(sender, pickupPointId).statusCode(201).extract();
        return new Booking(response.path("id"), response.path("trackingId"));
    }

    ValidatableResponse pay(Account sender, Booking booking, String phone) {
        return as(sender).body("""
                {"parcelId":"%s","phone":"%s"}
                """.formatted(booking.id(), phone)).post("/payments/mpesa/stk-push").then();
    }

    /** Pays and waits for the simulated M-Pesa result, which arrives in the background. */
    String payAndSettle(Account sender, Booking booking, String phone) {
        String paymentId = pay(sender, booking, phone).statusCode(200).extract().path("id");
        for (int i = 0; i < 100; i++) {
            String status = as(sender).get("/payments/mpesa/" + paymentId).then().statusCode(200).extract().path("status");
            if (!status.equals("PENDING")) {
                return status;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return fail("Payment never settled");
    }

    ValidatableResponse assign(Account admin, Booking booking, UUID driverId) {
        return as(admin).body("""
                {"driverId":"%s"}
                """.formatted(driverId)).patch("/admin/parcels/" + booking.id() + "/assign-driver").then();
    }

    ValidatableResponse drive(Account driver, Booking booking, String status) {
        return as(driver).body("""
                {"status":"%s","note":"by driver"}
                """.formatted(status)).patch("/driver/tasks/" + booking.id() + "/status").then();
    }

    ValidatableResponse takeOver(Account driver, Booking booking) {
        return as(driver).post("/driver/tasks/" + booking.id() + "/take-over").then();
    }

    String pinOf(Account sender, Booking booking) {
        return as(sender).get("/parcels/" + booking.trackingId() + "/pin").then().statusCode(200).extract().path("pin");
    }

    ValidatableResponse deliver(Account driver, Booking booking, String pin) {
        return as(driver).body("""
                {"status":"DELIVERED","pin":"%s"}
                """.formatted(pin)).patch("/driver/tasks/" + booking.id() + "/status").then();
    }

    ValidatableResponse handOver(Account agent, Booking booking, String pin) {
        return as(agent).body("""
                {"trackingId":"%s","action":"CHECK_OUT","pin":"%s"}
                """.formatted(booking.trackingId(), pin)).post("/pickup/activity").then();
    }

    ValidatableResponse shelf(Account agent, Booking booking, String action) {
        return as(agent).body("""
                {"trackingId":"%s","action":"%s"}
                """.formatted(booking.trackingId(), action)).post("/pickup/activity").then();
    }
}
