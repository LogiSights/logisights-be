package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.dispatch.DispatchService;
import com.logisights.parcel.repository.ParcelRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;

/** Tests allow two open parcels per driver, and parcels start in Kisumu so other tests' parcels stay out of it. */
@QuarkusTest
class DispatchTest extends ApiTestSupport {

    @Inject
    DispatchService dispatchService;
    @Inject
    ParcelRepository parcelRepository;

    Account sender;
    Account admin;

    @BeforeEach
    void accounts() {
        sender = account(UserRole.SENDER);
        admin = account(UserRole.ADMIN);
    }

    @AfterEach
    void everyoneGoesHome() {
        QuarkusTransaction.requiringNew().run(() -> userRepository.update("available = false where available = true"));
        autoAssign(true);
    }

    private void autoAssign(boolean on) {
        as(admin).body("{\"autoAssign\":%s}".formatted(on)).patch("/admin/dispatch").then().statusCode(200)
                .body("autoAssign", equalTo(on)).body("maxOpenParcels", equalTo(2));
    }

    private Account driverIn(ParcelCity city) {
        Account driver = account(UserRole.DRIVER);
        as(admin).body("{\"city\":\"%s\"}".formatted(city)).patch("/admin/drivers/" + driver.id() + "/city")
                .then().statusCode(200).body("baseCity", equalTo(city.name()));
        return driver;
    }

    private void goOnline(Account driver) {
        as(driver).body("{\"available\":true}").patch("/driver/availability").then().statusCode(200);
    }

    private Booking paidFromKisumu() {
        Booking booking = bookFrom(sender, ParcelCity.KISUMU);
        assertThat(payAndSettle(sender, booking, "254712345678")).isEqualTo("SUCCESS");
        return booking;
    }

    private String driverOf(Booking booking) {
        return as(admin).get("/parcels/" + booking.trackingId()).then().statusCode(200).extract().path("driverId");
    }

    private int tasksOf(Account driver) {
        return as(driver).get("/driver/tasks").then().statusCode(200).extract().jsonPath().getList("$").size();
    }

    private static boolean soon(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    /** Leaves nothing behind for the next test to pick up. */
    private void finish(Booking... bookings) {
        for (Booking booking : bookings) {
            as(admin).body("{\"status\":\"FAILED\",\"note\":\"test over\"}")
                    .patch("/admin/parcels/" + booking.id() + "/status").then().statusCode(200);
        }
    }

    @Test
    void newDriversWaitForApprovalBeforeTheyCanSignIn() {
        String email = UUID.randomUUID() + "@example.com";
        String body = """
                {"name":"Otieno","email":"%s","phone":"254712345678","password":"password123","role":"DRIVER"%s}
                """;
        given().contentType("application/json").body(body.formatted(email, "")).post("/auth/register")
                .then().statusCode(400).body("message", containsString("city"));
        String id = given().contentType("application/json").body(body.formatted(email, ",\"baseCity\":\"KISUMU\""))
                .post("/auth/register").then().statusCode(201)
                .body("status", equalTo("PENDING")).body("baseCity", equalTo("KISUMU")).extract().path("id");

        String login = "{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email);
        given().contentType("application/json").body(login).post("/auth/login")
                .then().statusCode(403).body("message", containsString("checking your account"));
        Booking booking = paidFromKisumu();
        assign(admin, booking, UUID.fromString(id)).statusCode(409).body("message", containsString("not been approved"));

        as(admin).body("{\"status\":\"PENDING\"}").patch("/admin/users/" + id + "/status").then().statusCode(400);
        as(admin).body("{\"status\":\"ACTIVE\"}").patch("/admin/users/" + id + "/status").then().statusCode(200);
        given().contentType("application/json").body(login).post("/auth/login").then().statusCode(200);
        finish(booking);
    }

    @Test
    void pendingPickupAgentsHaveNoAccessAndCannotRunAPoint() {
        Account agent = account(UserRole.PICKUP);
        QuarkusTransaction.requiringNew().run(() ->
                userRepository.findById(agent.id()).status = UserStatus.PENDING);
        as(agent).get("/pickup/inventory").then().statusCode(401);
        as(admin).body("""
                {"name":"New point","address":"Links Road","city":"MOMBASA","staffUserId":"%s"}
                """.formatted(agent.id())).post("/admin/pickup-points").then().statusCode(400);
    }

    @Test
    void parcelsAreSharedOutUntilEveryDriverIsFull() throws InterruptedException {
        Account first = driverIn(ParcelCity.KISUMU);
        Account second = driverIn(ParcelCity.KISUMU);
        Account elsewhere = driverIn(ParcelCity.MOMBASA);
        Account offline = driverIn(ParcelCity.KISUMU);
        Stream.of(first, second, elsewhere).forEach(this::goOnline);

        Booking[] bookings = new Booking[5];
        for (int i = 0; i < 4; i++) {
            Booking booking = bookings[i] = paidFromKisumu();
            assertThat(soon(() -> driverOf(booking) != null)).isTrue();
            assertThat(Math.abs(tasksOf(first) - tasksOf(second))).isLessThanOrEqualTo(1);
        }
        bookings[4] = paidFromKisumu();
        Thread.sleep(300);
        assertThat(driverOf(bookings[4])).isNull();
        assertThat(List.of(tasksOf(first), tasksOf(second), tasksOf(elsewhere), tasksOf(offline)))
                .containsExactly(2, 2, 0, 0);
        as(admin).get("/admin/dispatch").then().body("waitingParcels", greaterThanOrEqualTo(1));
        as(admin).queryParam("size", 100).get("/admin/parcels").then()
                .body("items.find { it.parcel.id == '%s' }.autoAssigned".formatted(bookings[0].id()), equalTo(true));

        goOnline(offline);
        assertThat(soon(() -> offline.id().toString().equals(driverOf(bookings[4])))).isTrue();
        finish(bookings);
    }

    @Test
    void switchedOffOnlyAnAdminAssigns() throws InterruptedException {
        autoAssign(false);
        Account driver = driverIn(ParcelCity.KISUMU);
        goOnline(driver);
        Booking byHand = paidFromKisumu();
        Booking waiting = paidFromKisumu();
        Thread.sleep(300);
        assertThat(driverOf(byHand)).isNull();

        assign(admin, byHand, driver.id()).statusCode(200);
        as(admin).queryParam("size", 100).get("/admin/parcels").then()
                .body("items.find { it.parcel.id == '%s' }.autoAssigned".formatted(byHand.id()), equalTo(false));
        autoAssign(true);
        assertThat(soon(() -> driverOf(waiting) != null)).isTrue();
        as(sender).get("/admin/dispatch").then().statusCode(403);
        finish(byHand, waiting);
    }

    @Test
    void aSuspendedDriversUncollectedParcelsGoToSomeoneElse() throws InterruptedException {
        Account driver = driverIn(ParcelCity.KISUMU);
        goOnline(driver);
        Booking collected = paidFromKisumu();
        Booking uncollected = paidFromKisumu();
        assertThat(soon(() -> tasksOf(driver) == 2)).isTrue();
        drive(driver, collected, "COLLECTED").statusCode(200);

        Account replacement = driverIn(ParcelCity.KISUMU);
        goOnline(replacement);
        as(admin).body("{\"status\":\"SUSPENDED\"}").patch("/admin/users/" + driver.id() + "/status")
                .then().statusCode(200);
        assertThat(soon(() -> replacement.id().toString().equals(driverOf(uncollected)))).isTrue();
        assertThat(driverOf(collected)).isEqualTo(driver.id().toString());
        finish(collected, uncollected);
    }

    @Test
    void assigningFromSeveralPlacesAtOnceNeverOverfillsADriver() {
        autoAssign(false);
        List<Booking> bookings = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            bookings.add(paidFromKisumu());
        }
        Account driver = driverIn(ParcelCity.KISUMU);
        goOnline(driver);
        autoAssign(true);
        CompletableFuture.allOf(Stream.generate(() -> CompletableFuture.runAsync(dispatchService::assignWaitingNow))
                .limit(6).toArray(CompletableFuture[]::new)).join();
        assertThat(tasksOf(driver)).isEqualTo(2);
        finish(bookings.toArray(Booking[]::new));
    }

    private String ownerOf(Booking booking, String field) {
        return as(admin).get("/parcels/" + booking.trackingId()).then().statusCode(200).extract().path(field);
    }

    /** Pretends the driver was chosen three hours ago. The limit is two. */
    private void chosenLongAgo(Booking booking) {
        QuarkusTransaction.requiringNew().run(() -> parcelRepository.update("assignedAt = ?1 where id = ?2",
                Instant.now().minus(Duration.ofHours(3)), UUID.fromString(booking.id())));
        dispatchService.takeBackUncollected();
    }

    private boolean isOnline(Account driver) {
        return as(driver).get("/driver/earnings").then().extract().path("available");
    }

    private void adminsHeard(String title, int times) {
        as(admin).queryParam("size", 100).get("/notifications").then()
                .body("items.findAll { it.title == '%s' }".formatted(title), hasSize(times));
    }

    @Test
    void aParcelNobodyCollectsGoesToTheNextDriverAndThenToAnAdmin() throws InterruptedException {
        Account forgetful = driverIn(ParcelCity.KISUMU);
        goOnline(forgetful);
        Booking booking = paidFromKisumu();
        assertThat(soon(() -> driverOf(booking) != null)).isTrue();
        dispatchService.takeBackUncollected();
        assertThat(driverOf(booking)).isEqualTo(forgetful.id().toString());

        Account next = driverIn(ParcelCity.KISUMU);
        goOnline(next);
        String alert = "Nobody has collected " + booking.trackingId();
        chosenLongAgo(booking);
        assertThat(driverOf(booking)).isEqualTo(next.id().toString());
        assertThat(isOnline(forgetful)).isFalse();
        as(forgetful).get("/notifications").then()
                .body("items[0].title", equalTo(booking.trackingId() + " is no longer yours"));
        adminsHeard(alert, 0);

        chosenLongAgo(booking);
        assertThat(driverOf(booking)).isNull();
        adminsHeard(alert, 1);
        dispatchService.takeBackUncollected();
        adminsHeard(alert, 1);
        finish(booking);
    }

    @Test
    void aCollectedParcelStaysWithItsDriver() throws InterruptedException {
        Account driver = driverIn(ParcelCity.KISUMU);
        goOnline(driver);
        Booking booking = paidFromKisumu();
        assertThat(soon(() -> driverOf(booking) != null)).isTrue();
        drive(driver, booking, "COLLECTED").statusCode(200);
        chosenLongAgo(booking);
        assertThat(driverOf(booking)).isEqualTo(driver.id().toString());
        assertThat(isOnline(driver)).isTrue();
        finish(booking);
    }

    @Test
    void anArrivedParcelIsOfferedToDriversInTheDestinationCity() throws InterruptedException {
        Account longTrip = driverIn(ParcelCity.NAIROBI);
        Account first = driverIn(ParcelCity.MOMBASA);
        goOnline(first);
        Booking booking = book(sender, null);
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, longTrip.id()).statusCode(200);
        Stream.of("COLLECTED", "IN_TRANSIT", "ARRIVED")
                .forEach(status -> drive(longTrip, booking, status).statusCode(200));
        assertThat(soon(() -> first.id().toString().equals(ownerOf(booking, "nextDriverId")))).isTrue();
        assertThat(driverOf(booking)).isEqualTo(longTrip.id().toString());

        chosenLongAgo(booking);
        assertThat(ownerOf(booking, "nextDriverId")).isNull();
        assertThat(isOnline(first)).isFalse();
        adminsHeard("Nobody has collected " + booking.trackingId(), 1);

        Account second = driverIn(ParcelCity.MOMBASA);
        goOnline(second);
        assertThat(soon(() -> second.id().toString().equals(ownerOf(booking, "nextDriverId")))).isTrue();
        takeOver(second, booking).statusCode(200);
        assertThat(driverOf(booking)).isEqualTo(second.id().toString());
        finish(booking);
    }
}
