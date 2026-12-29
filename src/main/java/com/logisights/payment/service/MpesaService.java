package com.logisights.payment.service;

import com.logisights.pickup.repository.PickupPointRepository;
import com.logisights.payment.dto.CollectRequest;
import com.logisights.common.PaymentPurpose;
import com.logisights.common.Money;
import com.logisights.common.FeePayer;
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
import java.util.UUID;

@ApplicationScoped
public class MpesaService {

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
    PickupPointRepository pickupPointRepository;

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
        if (parcel.feePayer == FeePayer.RECIPIENT) {
            throw ApiException.conflict("The recipient pays for this delivery");
        }
        if (parcel.status != ParcelStatus.PENDING) {
            throw ApiException.conflict("This booking was cancelled");
        }
        return prompt(parcel, request.phone(), parcel.costKes, PaymentPurpose.FEE, senderId);
    }

    /** Asks the recipient to pay by M-Pesa while the driver or agent is with them. */
    @Transactional
    public PaymentDto collect(UUID userId, CollectRequest request) {
        ParcelEntity parcel = parcelRepository.lockByTrackingId(request.trackingId())
                .filter(p -> isHandingOver(p, userId))
                .orElseThrow(() -> ApiException.notFound("You have no parcel to hand over with this tracking ID"));
        if (!parcel.owesOnDelivery()) {
            throw ApiException.conflict("There is nothing left to pay for this parcel");
        }
        String phone = request.phone() == null ? parcel.recipientPhone : request.phone();
        return prompt(parcel, phone, parcel.toCollectKes(), PaymentPurpose.COLLECTION, userId);
    }

    private boolean isHandingOver(ParcelEntity parcel, UUID userId) {
        return parcel.pickupPointId == null
                ? parcel.status == ParcelStatus.OUT_FOR_DELIVERY && userId.equals(parcel.driverId)
                : parcel.status == ParcelStatus.READY_FOR_PICKUP
                        && pickupPointRepository.isStaffedBy(parcel.pickupPointId, userId);
    }

    private PaymentDto prompt(ParcelEntity parcel, String phone, BigDecimal amount, PaymentPurpose purpose, UUID requestedBy) {
        if (paymentRepository.isPromptWaiting(parcel.id)) {
            throw ApiException.conflict("A payment prompt is already waiting on the phone");
        }
        PaymentEntity payment = new PaymentEntity();
        payment.parcelId = parcel.id;
        payment.phone = phone;
        payment.amountKes = amount;
        payment.purpose = purpose;
        payment.requestedBy = requestedBy;
        payment.providerReference = gateway.get().request(new StkPush(phone, amount.longValueExact(), parcel.trackingId));
        paymentRepository.persist(payment);
        return PaymentDto.from(payment);
    }

    public PaymentDto getForRequester(UUID paymentId, UUID userId) {
        return paymentRepository.findByIdOptional(paymentId)
                .filter(payment -> userId.equals(payment.requestedBy))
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
        if (payment.purpose == PaymentPurpose.COLLECTION) {
            // Whoever asked for the prompt is watching it, so a refusal needs no message.
            if (success && !parcelService.collected(parcel, Money.ksh(payment.amountKes) + " paid by M-Pesa on delivery")) {
                Log.error("Parcel " + parcel.trackingId + " was paid twice, refund payment " + payment.id);
            }
            return;
        }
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
