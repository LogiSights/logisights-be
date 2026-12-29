package com.logisights.integration;

import com.logisights.common.PaymentStatus;
import com.logisights.common.UserRole;
import com.logisights.payment.entity.PaymentEntity;
import com.logisights.payment.repository.PaymentRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

@QuarkusTest
class PaymentTest extends ApiTestSupport {

    private static final String SECRET = "changeme";

    @Inject
    PaymentRepository paymentRepository;

    Account sender;
    Booking booking;

    @BeforeEach
    void bookAParcel() {
        sender = account(UserRole.SENDER);
        booking = book(sender, null);
    }

    /** A prompt that is waiting for its result, without the simulator answering it. */
    private String waitingPayment() {
        return QuarkusTransaction.requiringNew().call(() -> {
            PaymentEntity payment = new PaymentEntity();
            payment.parcelId = UUID.fromString(booking.id());
            payment.requestedBy = sender.id();
            payment.phone = "254712345678";
            payment.amountKes = new BigDecimal("300.00");
            payment.providerReference = "ws_CO_" + UUID.randomUUID();
            paymentRepository.persist(payment);
            return payment.providerReference;
        });
    }

    private ValidatableResponse callback(String secret, String reference, int resultCode, Object amount) {
        return given().contentType(ContentType.JSON).body("""
                {"Body":{"stkCallback":{"MerchantRequestID":"m","CheckoutRequestID":"%s","ResultCode":%d,"ResultDesc":"d",
                 "CallbackMetadata":{"Item":[{"Name":"Balance"},{"Name":"Amount","Value":%s}]}}}}
                """.formatted(reference, resultCode, amount)).post("/payments/mpesa/callback/" + secret).then();
    }

    private PaymentStatus statusOf(String reference) {
        return QuarkusTransaction.requiringNew().call(() ->
                paymentRepository.<PaymentEntity>find("providerReference", reference).firstResult().status);
    }

    private void assertPaid(boolean paid) {
        as(sender).get("/parcels/" + booking.trackingId()).then()
                .body("paid", equalTo(paid)).body("status", equalTo("PENDING"));
    }

    @Test
    void payingMarksTheParcelPaidWithoutMovingIt() {
        assertThat(payAndSettle(sender, booking, "254712345678")).isEqualTo("SUCCESS");
        assertPaid(true);
        pay(sender, booking, "254712345678").statusCode(409);
    }

    @Test
    void aDeclinedPaymentCanBeTriedAgain() {
        assertThat(payAndSettle(sender, booking, "254712340000")).isEqualTo("FAILED");
        assertPaid(false);
        assertThat(payAndSettle(sender, booking, "254712345678")).isEqualTo("SUCCESS");
    }

    @Test
    void onlyOnePromptWaitsAtATime() {
        waitingPayment();
        pay(sender, booking, "254712345678").statusCode(409);
    }

    @Test
    void onlyTheOwnerCanPayOrSeeThePayment() {
        Account stranger = account(UserRole.SENDER);
        pay(stranger, booking, "254712345678").statusCode(404);
        String id = pay(sender, booking, "254712345678").statusCode(200).extract().path("id");
        as(stranger).get("/payments/mpesa/" + id).then().statusCode(404);
        pay(sender, booking, "0712345678").statusCode(400);
    }

    @Test
    void callbackNeedsTheSecret() {
        String reference = waitingPayment();
        callback("wrong", reference, 0, 300).statusCode(404);
        assertThat(statusOf(reference)).isEqualTo(PaymentStatus.PENDING);
        callback(SECRET, reference, 0, "300.00").statusCode(200);
        assertThat(statusOf(reference)).isEqualTo(PaymentStatus.SUCCESS);
        assertPaid(true);
    }

    @Test
    void wrongAmountIsNotAccepted() {
        String reference = waitingPayment();
        callback(SECRET, reference, 0, 1).statusCode(200);
        assertThat(statusOf(reference)).isEqualTo(PaymentStatus.FAILED);
        assertPaid(false);
    }

    @Test
    void aRepeatedCallbackCannotChangeTheResult() {
        String reference = waitingPayment();
        callback(SECRET, reference, 1032, 300).statusCode(200);
        callback(SECRET, reference, 0, 300).statusCode(200);
        assertThat(statusOf(reference)).isEqualTo(PaymentStatus.FAILED);
        assertPaid(false);
    }

    @Test
    void aSecondSuccessfulPaymentIsKeptOnRecordForARefund() {
        String first = waitingPayment();
        String second = waitingPayment();
        callback(SECRET, first, 0, 300).statusCode(200);
        callback(SECRET, second, 0, 300).statusCode(200);
        assertThat(statusOf(second)).isEqualTo(PaymentStatus.SUCCESS);
        as(sender).get("/parcels/" + booking.trackingId() + "/history").then().body("size()", equalTo(2));
    }

    @Test
    void unknownOrEmptyCallbacksAreIgnored() {
        callback(SECRET, "nope", 0, 300).statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/payments/mpesa/callback/" + SECRET)
                .then().statusCode(200);
    }
}
