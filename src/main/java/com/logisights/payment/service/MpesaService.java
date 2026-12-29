package com.logisights.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.ParcelStatus;
import com.logisights.common.PaymentStatus;
import com.logisights.notification.MailSender;
import com.logisights.notification.inbox.InboxService;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.parcel.service.ParcelService;
import com.logisights.payment.dto.MpesaCallbackPayload;
import com.logisights.payment.dto.PaymentDto;
import com.logisights.payment.dto.StkPushInitiateRequest;
import com.logisights.payment.entity.PaymentEntity;
import com.logisights.payment.gateway.MpesaGateway;
import com.logisights.payment.gateway.StkPush;
import com.logisights.payment.repository.PaymentRepository;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@ApplicationScoped
public class MpesaService {

    /** How long a prompt stays on the customer's phone before it is worth sending another. */
    private static final Duration PROMPT_LIFETIME = Duration.ofSeconds(90);

    @Inject
    Instance<MpesaGateway> gateway;

    @Inject
    PaymentRepository paymentRepository;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    ParcelService parcelService;

    @Inject
    UserRepository userRepository;

    @Inject
    InboxService inboxService;

    @Inject
    MailSender mailSender;

    @Inject
    ObjectMapper objectMapper;

    @ConfigProperty(name = "mpesa.callback-secret")
    String callbackSecret;

    @Transactional
    public PaymentDto initiateStkPush(UUID senderId, StkPushInitiateRequest request) {
        ParcelEntity parcel = parcelRepository.lockById(request.parcelId())
                .filter(p -> p.senderId.equals(senderId))
                .orElseThrow(() -> ApiException.notFound("Parcel not found"));
        if (parcel.paidAt != null) {
            throw ApiException.conflict("This parcel is already paid for");
        }
        if (parcel.status != ParcelStatus.PENDING) {
            throw ApiException.conflict("This booking was cancelled");
        }
        if (paymentRepository.hasPendingSince(parcel.id, Instant.now().minus(PROMPT_LIFETIME))) {
            throw ApiException.conflict("A payment prompt is already waiting on the phone");
        }

        PaymentEntity payment = new PaymentEntity();
        payment.parcelId = parcel.id;
        payment.phone = request.phone();
        payment.amountKes = parcel.costKes;
        payment.providerReference = gateway.get().request(
                new StkPush(request.phone(), parcel.costKes.longValueExact(), parcel.trackingId));
        paymentRepository.persist(payment);
        return PaymentDto.from(payment);
    }

    public PaymentDto getForSender(UUID paymentId, UUID senderId) {
        return paymentRepository.findByIdOptional(paymentId)
                .filter(payment -> parcelRepository.findByIdOptional(payment.parcelId)
                        .map(parcel -> parcel.senderId.equals(senderId))
                        .orElse(false))
                .map(PaymentDto::from)
                .orElseThrow(() -> ApiException.notFound("Payment not found"));
    }

    public boolean isCallbackSecret(String candidate) {
        return MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8),
                callbackSecret.getBytes(StandardCharsets.UTF_8));
    }

    @Transactional
    public void handleCallback(MpesaCallbackPayload payload) {
        if (payload == null || payload.Body() == null || payload.Body().stkCallback() == null) {
            Log.warn("Ignored an M-Pesa callback with no result in it");
            return;
        }
        var result = payload.Body().stkCallback();
        PaymentEntity payment = paymentRepository.lockByProviderReference(result.CheckoutRequestID()).orElse(null);
        if (payment == null) {
            Log.warn("M-Pesa callback for unknown CheckoutRequestID: " + result.CheckoutRequestID());
            return;
        }
        if (payment.status != PaymentStatus.PENDING) {
            Log.info("Ignored a repeated M-Pesa callback for payment " + payment.id);
            return;
        }

        payment.rawCallback = toJson(payload);
        boolean success = result.ResultCode() == 0 && amountMatches(result, payment);
        payment.status = success ? PaymentStatus.SUCCESS : PaymentStatus.FAILED;

        ParcelEntity parcel = parcelRepository.lockById(payment.parcelId)
                .orElseThrow(() -> new IllegalStateException("Payment " + payment.id + " has no parcel"));
        UserEntity sender = userRepository.findById(parcel.senderId);
        if (success) {
            if (!parcelService.markPaid(parcel, "Payment confirmed via M-Pesa")) {
                Log.error("Parcel " + parcel.trackingId + " was paid twice, refund payment " + payment.id);
            }
            mailSender.sendPaymentConfirmation(sender.email, sender.name, parcel.trackingId, payment.amountKes);
        } else {
            inboxService.paymentFailed(parcel);
            mailSender.sendPaymentFailed(sender.email, sender.name, parcel.trackingId);
        }
    }

    private boolean amountMatches(MpesaCallbackPayload.StkCallback result, PaymentEntity payment) {
        if (result.CallbackMetadata() == null) {
            return false;
        }
        return result.CallbackMetadata().Item().stream()
                .filter(item -> "Amount".equals(item.Name()) && item.Value() != null)
                .findFirst()
                .map(item -> {
                    BigDecimal paid = new BigDecimal(item.Value().toString());
                    boolean matches = paid.compareTo(payment.amountKes) == 0;
                    if (!matches) {
                        Log.error("M-Pesa reported " + paid + " but payment " + payment.id
                                + " expected " + payment.amountKes);
                    }
                    return matches;
                })
                .orElse(false);
    }

    private String toJson(MpesaCallbackPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            Log.error("Failed to serialize M-Pesa callback payload", e);
            return null;
        }
    }
}
