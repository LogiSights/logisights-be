package com.logisights.integration;

import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;

@QuarkusTest
class InboxTest extends ApiTestSupport {

    Account sender;
    Account driver;
    Account admin;

    @BeforeEach
    void accounts() {
        sender = account(UserRole.SENDER);
        driver = account(UserRole.DRIVER);
        admin = account(UserRole.ADMIN);
    }

    @Test
    void everyoneInvolvedHearsAboutAParcel() {
        Account agent = account(UserRole.PICKUP);
        Account replaced = account(UserRole.DRIVER);
        Booking booking = book(sender, pickupPoint(ParcelCity.MOMBASA, agent.id()));
        String id = booking.trackingId();
        payAndSettle(sender, booking, "254712345678");
        assign(admin, booking, replaced.id()).statusCode(200);
        assign(admin, booking, driver.id()).statusCode(200);
        drive(driver, booking, "COLLECTED").statusCode(200);
        drive(driver, booking, "FAILED").statusCode(200);
        drive(driver, booking, "OUT_FOR_DELIVERY").statusCode(200);
        shelf(agent, booking, "CHECK_IN").statusCode(200);
        handOver(agent, booking, pinOf(sender, booking)).statusCode(200);

        as(sender).get("/notifications").then().statusCode(200)
                .body("unread", equalTo(6))
                .body("items.title", contains(id + " was delivered", id + " is ready for pickup",
                        id + " is out for delivery", "We could not deliver " + id, "We have collected " + id,
                        "Payment received for " + id))
                .body("items.link", everyItem(equalTo("/sender/track/" + id)));
        as(driver).get("/notifications").then().body("items.title", contains("Collect " + id))
                .body("items[0].body", equalTo("Nairobi to Mombasa, 2 kg."));
        as(replaced).get("/notifications").then()
                .body("items.title", contains(id + " went to another driver", "Collect " + id));
        as(agent).get("/notifications").then().body("items.title", contains(id + " is coming to your point"));
        as(admin).get("/notifications").then().body("items.title", hasItem("Delivery problem with " + id));
    }

    @Test
    void readingClearsTheCountForThatPersonOnly() {
        Booking booking = book(sender, null);
        payAndSettle(sender, booking, "254712340000");
        payAndSettle(sender, booking, "254712345678");
        String failed = as(sender).queryParam("type", "ACTION").get("/notifications").then()
                .body("unread", equalTo(2)).body("items", hasSize(1))
                .body("items[0].title", containsString("did not go through")).extract().path("items[0].id");

        as(driver).post("/notifications/" + failed + "/read").then().statusCode(204);
        as(sender).get("/notifications").then().body("unread", equalTo(2));
        as(sender).post("/notifications/" + failed + "/read").then().statusCode(204);
        as(sender).queryParam("unread", true).get("/notifications").then()
                .body("unread", equalTo(1)).body("items", hasSize(1));
        as(sender).post("/notifications/read-all").then().statusCode(200).body("marked", equalTo(1));
        as(sender).get("/notifications").then().body("unread", equalTo(0)).body("items.read", everyItem(equalTo(true)));
        given().get("/notifications").then().statusCode(401);
    }

    @Test
    void adminsHearAboutAccountsToApprove() {
        String name = "Otieno " + UUID.randomUUID();
        given().contentType("application/json").body("""
                {"name":"%s","email":"%s@example.com","phone":"254712345678","password":"password123",
                 "role":"DRIVER","baseCity":"KISUMU"}
                """.formatted(name, UUID.randomUUID())).post("/auth/register").then().statusCode(201);
        as(admin).get("/notifications").then()
                .body("items.find { it.title == 'Approve %s?' }.body".formatted(name), containsString("driver in Kisumu"));
    }
}
