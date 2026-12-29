package com.logisights.integration;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.auth.service.JwtService;
import com.logisights.common.AfterCommit;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.common.UserRole;
import com.logisights.driver.entity.DriverEarningsEntity;
import com.logisights.driver.repository.DriverEarningsRepository;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.entity.ParcelStatusHistoryEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.parcel.repository.ParcelStatusHistoryRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Drives the API over HTTP against the Flyway schema, which mocked unit tests cannot vouch for.
 */
@QuarkusTest
class RealSchemaTest {

    @Inject
    UserRepository userRepository;
    @Inject
    ParcelRepository parcelRepository;
    @Inject
    ParcelStatusHistoryRepository historyRepository;
    @Inject
    DriverEarningsRepository driverEarningsRepository;
    @Inject
    JwtService jwtService;
    @Inject
    AfterCommit afterCommit;

    @Test
    void registersLogsInAndBooks() {
        String email = UUID.randomUUID() + "@example.com";
        given().contentType(ContentType.JSON)
                .body("""
                        {"name":"Jane","email":"%s","phone":"254712345678","password":"password123","role":"SENDER"}
                        """.formatted(email))
                .post("/auth/register").then().statusCode(201).body("role", equalTo("SENDER"));

        String token = given().contentType(ContentType.JSON)
                .body("""
                        {"email":"%s","password":"password123"}
                        """.formatted(email))
                .post("/auth/login").then().statusCode(200).extract().path("token");

        given().contentType(ContentType.JSON).auth().oauth2(token)
                .body("""
                        {"recipientName":"Bob","recipientPhone":"254700111222","destinationAddress":"Moi Ave",
                         "originCity":"NAIROBI","city":"KISUMU","weightKg":2.25,"parcelType":"STANDARD"}
                        """)
                .post("/parcels").then().statusCode(201)
                .body("trackingId", notNullValue())
                .body("costKes", equalTo(513.00f));
    }

    @Test
    void adminStatisticsRead() {
        UserEntity admin = user(UserRole.ADMIN);
        QuarkusTransaction.requiringNew().run(() -> {
            ParcelEntity parcel = new ParcelEntity();
            parcel.trackingId = "LGS-" + UUID.randomUUID().toString().substring(0, 6);
            parcel.senderId = admin.id;
            parcel.recipientName = "Bob";
            parcel.recipientPhone = "254700111222";
            parcel.destinationAddress = "Moi Ave";
            parcel.originCity = ParcelCity.NAIROBI;
            parcel.city = ParcelCity.MOMBASA;
            parcel.deliveryPin = "123456";
            parcel.weightKg = BigDecimal.ONE;
            parcel.parcelType = "STANDARD";
            parcel.costKes = new BigDecimal("250.00");
            parcel.status = ParcelStatus.DELIVERED;
            parcelRepository.persist(parcel);
            ParcelStatusHistoryEntity delivered = new ParcelStatusHistoryEntity();
            delivered.parcelId = parcel.id;
            delivered.status = ParcelStatus.DELIVERED;
            historyRepository.persist(delivered);
        });
        String token = jwtService.issue(admin);

        given().auth().oauth2(token).get("/admin/stats/summary")
                .then().statusCode(200).body("parcelsToday", greaterThanOrEqualTo(1));
        given().auth().oauth2(token).get("/admin/stats/delivery-trend")
                .then().statusCode(200).body("size()", greaterThanOrEqualTo(1));
        given().auth().oauth2(token).get("/admin/stats/status-breakdown")
                .then().statusCode(200).body("status", hasItem("DELIVERED"));
        given().auth().oauth2(token).get("/admin/stats/top-cities")
                .then().statusCode(200).body("city", hasItem("MOMBASA"));
    }

    @Test
    void weeklyEarningsQueryAcceptsAnInstant() {
        assertThat(driverEarningsRepository.<DriverEarningsEntity>list("driverId = ?1 and createdAt >= ?2",
                UUID.randomUUID(), Instant.now().minus(7, ChronoUnit.DAYS))).isEmpty();
    }

    @Test
    void afterCommitRunsOnCommitAndNotOnRollback() throws InterruptedException {
        CountDownLatch committed = new CountDownLatch(1);
        AtomicBoolean rolledBackRan = new AtomicBoolean();

        QuarkusTransaction.begin();
        afterCommit.run("rolled back", () -> rolledBackRan.set(true));
        QuarkusTransaction.rollback();
        QuarkusTransaction.requiringNew().run(() -> {
            afterCommit.run("fails quietly", () -> {
                throw new IllegalStateException("expected in this test");
            });
            afterCommit.run("committed", committed::countDown);
            assertThat(committed.getCount()).isEqualTo(1);
        });

        assertThat(committed.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(rolledBackRan).isFalse();
    }

    private UserEntity user(UserRole role) {
        return QuarkusTransaction.requiringNew().call(() -> {
            UserEntity user = new UserEntity();
            user.name = role.name();
            user.email = UUID.randomUUID() + "@example.com";
            user.passwordHash = "unused";
            user.role = role;
            userRepository.persist(user);
            return user;
        });
    }

    @Test
    void anyoneCanReadThePrices() {
        given().get("/public/prices").then().statusCode(200)
                .body("baseKes", equalTo(200)).body("perKgKes", equalTo(50)).body("routes", hasSize(36))
                .body("routes.find { it.from == 'NAIROBI' && it.to == 'MOMBASA' }.distanceKes", equalTo(241.0f));
    }
}
