package com.logisights.parcel.service;

import com.logisights.payment.repository.PaymentRepository;
import com.logisights.common.Money;
import com.logisights.common.FeePayer;
import com.logisights.cash.CashService;
import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.ParcelStatus;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.dispatch.DispatchService;
import com.logisights.driver.dto.DriverTaskDto;
import com.logisights.driver.entity.DriverEarningsEntity;
import com.logisights.driver.entity.EarningsLeg;
import com.logisights.driver.repository.DriverEarningsRepository;
import com.logisights.intelligence.PredictionService;
import com.logisights.notification.MailSender;
import com.logisights.notification.RecipientNotifier;
import com.logisights.notification.inbox.InboxService;
import com.logisights.parcel.dto.BookParcelRequest;
import com.logisights.parcel.dto.DeliveryPinDto;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.dto.ParcelHistoryDto;
import com.logisights.parcel.dto.UpdateStatusRequest;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.entity.ParcelStatusHistoryEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.parcel.repository.ParcelStatusHistoryRepository;
import com.logisights.pickup.entity.PickupPointEntity;
import com.logisights.pickup.repository.PickupPointRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class ParcelService {

    private static final String TRACKING_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final SecureRandom random = new SecureRandom();

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    ParcelStatusHistoryRepository historyRepository;

    @Inject
    DriverEarningsRepository driverEarningsRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    PickupPointRepository pickupPointRepository;

    @Inject
    PricingService pricingService;

    @Inject
    MailSender mailSender;

    @Inject
    RecipientNotifier recipientNotifier;

    @Inject
    InboxService inboxService;

    @Inject
    PredictionService predictionService;

    @Inject
    DispatchService dispatchService;

    @Inject
    CashService cashService;

    @Inject
    PaymentRepository paymentRepository;

    @ConfigProperty(name = "driver.earnings-per-delivery-kes")
    BigDecimal earningsPerDelivery;

    @ConfigProperty(name = "driver.earnings-per-long-trip-kes")
    BigDecimal earningsPerLongTrip;

    @ConfigProperty(name = "app.frontend-base-url")
    String frontendBaseUrl;

    @Transactional
    public ParcelDto book(UUID senderId, BookParcelRequest request) {
        if (request.pickupPointId() != null) {
            PickupPointEntity point = pickupPointRepository.findByIdOptional(request.pickupPointId())
                    .orElseThrow(() -> ApiException.badRequest("Pickup point not found"));
            if (point.city != request.city()) {
                throw ApiException.badRequest("That pickup point is not in the destination city");
            }
        }

        ParcelEntity parcel = new ParcelEntity();
        parcel.trackingId = generateTrackingId();
        parcel.senderId = senderId;
        parcel.recipientName = request.recipientName();
        parcel.recipientPhone = request.recipientPhone();
        parcel.recipientEmail = request.recipientEmail();
        parcel.destinationAddress = request.destinationAddress();
        parcel.originCity = request.originCity();
        parcel.city = request.city();
        parcel.weightKg = request.weightKg();
        parcel.lengthCm = request.lengthCm();
        parcel.widthCm = request.widthCm();
        parcel.heightCm = request.heightCm();
        parcel.parcelType = request.parcelType();
        parcel.pickupPointId = request.pickupPointId();
        parcel.costKes = pricingService.computeCost(request.originCity(), request.city(), request.weightKg());
        parcel.feePayer = request.feePayer() == null ? FeePayer.SENDER : request.feePayer();
        parcel.goodsAmountKes = request.goodsAmountKes() == null ? BigDecimal.ZERO : request.goodsAmountKes();
        parcel.status = ParcelStatus.PENDING;
        parcel.deliveryPin = DeliveryPin.generate();
        parcelRepository.persist(parcel);
        recordHistory(parcel, senderId, "Parcel booked");
        predictionService.checkForAnomalies(parcel);
        if (parcel.feePayer == FeePayer.RECIPIENT) {
            makeReady(parcel);
        }

        UserEntity sender = userRepository.findById(senderId);
        if (sender != null) {
            mailSender.sendBookingConfirmation(sender.email, sender.name, parcel.trackingId,
                    parcel.costKes, parcel.destinationAddress, trackUrl(parcel.trackingId));
        }
        return ParcelDto.from(parcel);
    }

    /** Looks a parcel up by tracking ID. Anyone without a reason to see it gets the same 404 as a wrong ID. */
    public ParcelDto getVisible(String trackingId, UUID userId, UserRole role) {
        return ParcelDto.from(findVisible(trackingId, userId, role));
    }

    public List<ParcelHistoryDto> history(String trackingId, UUID userId, UserRole role) {
        ParcelEntity parcel = findVisible(trackingId, userId, role);
        return historyRepository.findByParcel(parcel.id).stream().map(ParcelHistoryDto::from).toList();
    }

    /** For the sender only, who passes it on when the recipient did not get our message. */
    public DeliveryPinDto pin(String trackingId, UUID senderId) {
        return new DeliveryPinDto(findVisible(trackingId, senderId, UserRole.SENDER).deliveryPin);
    }

    public List<ParcelDto> listForSender(UUID senderId) {
        return parcelRepository.findBySender(senderId).stream().map(ParcelDto::from).toList();
    }

    public List<DriverTaskDto> listForDriver(UUID driverId) {
        return parcelRepository.findByDriver(driverId).stream()
                .map(parcel -> new DriverTaskDto(ParcelDto.from(parcel), handoverFor(parcel, driverId)))
                .toList();
    }

    private DriverTaskDto.Handover handoverFor(ParcelEntity parcel, UUID driverId) {
        if (parcel.nextDriverId == null) {
            return null;
        }
        boolean taking = driverId.equals(parcel.nextDriverId);
        UserEntity other = userRepository.findById(taking ? parcel.driverId : parcel.nextDriverId);
        return new DriverTaskDto.Handover(taking, other.name, other.phone);
    }

    /** The driver in the destination city confirms they have the parcel. From here on it is theirs. */
    @Transactional
    public ParcelDto takeOver(UUID parcelId, UUID driverId) {
        ParcelEntity parcel = lock(parcelId);
        if (!driverId.equals(parcel.nextDriverId)) {
            throw ApiException.forbidden("This parcel is not waiting for you");
        }
        handOverTo(parcel, driverId);
        return ParcelDto.from(parcel);
    }

    private void handOverTo(ParcelEntity parcel, UUID driverId) {
        payDriver(parcel, EarningsLeg.LONG_TRIP, earningsPerLongTrip);
        UUID previousDriverId = parcel.driverId;
        parcel.driverId = driverId;
        parcel.nextDriverId = null;
        parcel.handedOverAt = Instant.now();
        if (!driverId.equals(previousDriverId)) {
            recordHistory(parcel, driverId, "Taken over by a driver in the destination city");
            inboxService.takenOver(parcel, previousDriverId);
        }
    }

    @Transactional(dontRollbackOn = PinException.class)
    public ParcelDto updateByDriver(UUID parcelId, UUID driverId, UpdateStatusRequest request) {
        ParcelEntity parcel = lock(parcelId);
        if (!driverId.equals(parcel.driverId)) {
            throw ApiException.forbidden("You are not assigned to this parcel");
        }
        if (request.status() == ParcelStatus.READY_FOR_PICKUP) {
            throw ApiException.forbidden("The pickup point checks this parcel in");
        }
        if (request.status() == ParcelStatus.OUT_FOR_DELIVERY && parcel.needsTakeover()) {
            throw ApiException.conflict("Mark it arrived first. A driver there takes it to the door");
        }
        if (request.status() == ParcelStatus.DELIVERED && parcel.pickupPointId != null) {
            throw ApiException.conflict("This parcel goes to a pickup point, which hands it to the recipient");
        }
        if (request.status() == ParcelStatus.DELIVERED) {
            return ParcelDto.from(deliver(parcel, driverId, request.pin(), request.note(), request.cashReceived()));
        }
        return ParcelDto.from(changeStatus(parcel, driverId, request.status(), request.note()));
    }

    @Transactional
    public ParcelDto updateByAdmin(UUID parcelId, UUID adminId, UpdateStatusRequest request) {
        if (request.status() == ParcelStatus.DELIVERED && (request.note() == null || request.note().isBlank())) {
            throw ApiException.badRequest("Say why you are marking this delivered without the PIN");
        }
        ParcelEntity parcel = lock(parcelId);
        if (request.status() == ParcelStatus.DELIVERED && request.cashReceived()) {
            requireNext(parcel, ParcelStatus.DELIVERED);
            takeCash(parcel, whoHandsOver(parcel), adminId);
        }
        return ParcelDto.from(changeStatus(parcel, adminId, request.status(), request.note()));
    }

    /**
     * Completes a locked parcel once the recipient's PIN checks out. Transactions that call
     * this need dontRollbackOn = PinException.class, so that wrong tries are counted.
     */
    public ParcelEntity deliver(ParcelEntity parcel, UUID actorId, String pin, String note, boolean cashReceived) {
        requireNext(parcel, ParcelStatus.DELIVERED);
        // First, because a wrong PIN is saved too and must not leave cash recorded.
        DeliveryPin.verify(parcel, pin, Instant.now());
        if (cashReceived) {
            takeCash(parcel, actorId, actorId);
        }
        return changeStatus(parcel, actorId, ParcelStatus.DELIVERED, note);
    }

    private void takeCash(ParcelEntity parcel, UUID holderId, UUID recordedBy) {
        if (parcel.collectionKes().signum() == 0) {
            return;
        }
        if (paymentRepository.isPromptWaiting(parcel.id)) {
            throw ApiException.conflict("An M-Pesa prompt is still waiting on the phone. Try again when it has ended");
        }
        if (!collected(parcel, Money.ksh(parcel.collectionKes()) + " received in cash")) {
            throw ApiException.conflict("This was already paid by M-Pesa. Give the cash back");
        }
        cashService.cashCollected(parcel, holderId, recordedBy);
    }

    private UUID whoHandsOver(ParcelEntity parcel) {
        UUID holder = parcel.status == ParcelStatus.READY_FOR_PICKUP && parcel.pickupPointId != null
                ? pickupPointRepository.findById(parcel.pickupPointId).staffUserId
                : parcel.driverId;
        if (holder == null) {
            throw ApiException.conflict("Nobody is assigned who could have taken the cash");
        }
        return holder;
    }

    /** Records that the recipient paid. Returns false when they had paid already. */
    public boolean collected(ParcelEntity parcel, String note) {
        if (parcel.collectedAt != null) {
            return false;
        }
        parcel.collectedAt = Instant.now();
        if (parcel.feePayer == FeePayer.RECIPIENT) {
            parcel.paidAt = parcel.collectedAt;
        }
        recordHistory(parcel, null, note);
        return true;
    }

    /** Moves a locked parcel to its next status. Callers decide first whether this person may do it. */
    public ParcelEntity changeStatus(ParcelEntity parcel, UUID actorId, ParcelStatus next, String note) {
        requireNext(parcel, next);
        if (next == ParcelStatus.COLLECTED && parcel.readyAt == null) {
            throw ApiException.conflict("This parcel has not been paid for");
        }
        if (next == ParcelStatus.COLLECTED && parcel.driverId == null) {
            throw ApiException.conflict("Assign a driver before collection");
        }
        if (next == ParcelStatus.ARRIVED && !parcel.needsTakeover()) {
            throw ApiException.conflict("Only a parcel that changes drivers in another city is marked arrived");
        }
        if (next == ParcelStatus.DELIVERED && parcel.owesOnDelivery()) {
            throw ApiException.conflict("Collect " + Money.ksh(parcel.toCollectKes()) + " from the recipient first");
        }
        if (next == ParcelStatus.FAILED && (note == null || note.isBlank())) {
            throw ApiException.badRequest("Give a reason when a delivery fails");
        }

        parcel.status = next;
        // Whoever was on the way to take it over has nothing to take over any more.
        parcel.nextDriverId = null;
        recordHistory(parcel, actorId, note);
        if (next == ParcelStatus.ARRIVED) {
            dispatchService.assignSoon();
        }
        if (next == ParcelStatus.DELIVERED && parcel.driverId != null) {
            payForDelivery(parcel);
        }
        if (next == ParcelStatus.DELIVERED && parcel.goodsAmountKes.signum() > 0) {
            cashService.goodsSold(parcel, actorId);
        }
        notifySenderOfStatusChange(parcel, note);
        inboxService.statusChanged(parcel, note);
        notifyRecipientOfStatusChange(parcel);
        return parcel;
    }

    private static void requireNext(ParcelEntity parcel, ParcelStatus next) {
        if (!parcel.status.next().contains(next)) {
            throw ApiException.conflict("A parcel that is " + parcel.status.label()
                    + " cannot become " + next.label());
        }
    }

    @Transactional
    public ParcelDto assignDriver(UUID parcelId, UUID driverId) {
        ParcelEntity parcel = lock(parcelId);
        UserEntity driver = userRepository.lockDriver(driverId)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        if (driver.status != UserStatus.ACTIVE) {
            throw ApiException.conflict(driver.status == UserStatus.PENDING
                    ? "This driver has not been approved yet"
                    : "This driver's account is suspended");
        }
        if (parcel.status == ParcelStatus.ARRIVED && parcel.needsTakeover()) {
            if (driverId.equals(parcel.driverId)) {
                // An admin decided the first driver finishes the trip.
                handOverTo(parcel, driverId);
            } else if (!driverId.equals(parcel.nextDriverId)) {
                dispatchService.give(parcel, driver, false);
            }
            return ParcelDto.from(parcel);
        }
        if (parcel.status != ParcelStatus.PENDING) {
            throw ApiException.conflict("A driver already has this parcel");
        }
        if (parcel.readyAt == null) {
            throw ApiException.conflict("This parcel has not been paid for");
        }

        if (!driverId.equals(parcel.driverId)) {
            dispatchService.give(parcel, driver, false);
        }
        return ParcelDto.from(parcel);
    }

    /** Records a confirmed payment. Returns false when the parcel was already paid for. */
    public boolean markPaid(ParcelEntity parcel, String note) {
        if (parcel.paidAt != null) {
            return false;
        }
        parcel.paidAt = Instant.now();
        recordHistory(parcel, null, note);
        inboxService.paid(parcel);
        recipientNotifier.onTheWay(parcel);
        makeReady(parcel);
        return true;
    }

    /** From now on a driver may collect it. */
    private void makeReady(ParcelEntity parcel) {
        parcel.readyAt = Instant.now();
        predictionService.estimateDelivery(parcel, parcel.readyAt);
        dispatchService.assignSoon();
    }

    private ParcelEntity lock(UUID parcelId) {
        return parcelRepository.lockById(parcelId)
                .orElseThrow(() -> ApiException.notFound("Parcel not found"));
    }

    private ParcelEntity findVisible(String trackingId, UUID userId, UserRole role) {
        return parcelRepository.findByTrackingId(trackingId)
                .filter(parcel -> switch (role) {
                    case ADMIN -> true;
                    case SENDER -> userId.equals(parcel.senderId);
                    case DRIVER -> userId.equals(parcel.driverId) || userId.equals(parcel.nextDriverId);
                    case PICKUP -> parcel.pickupPointId != null
                            && pickupPointRepository.isStaffedBy(parcel.pickupPointId, userId);
                })
                .orElseThrow(() -> ApiException.notFound("No parcel found for tracking ID " + trackingId));
    }

    private void notifySenderOfStatusChange(ParcelEntity parcel, String note) {
        UserEntity sender = userRepository.findById(parcel.senderId);
        if (sender == null) {
            return;
        }
        if (parcel.status == ParcelStatus.DELIVERED) {
            mailSender.sendDeliveryReceipt(sender.email, sender.name, parcel.trackingId,
                    parcel.costKes, trackUrl(parcel.trackingId));
        } else {
            mailSender.sendStatusUpdate(sender.email, sender.name, parcel.trackingId,
                    parcel.status.label(), note, trackUrl(parcel.trackingId));
        }
    }

    private void notifyRecipientOfStatusChange(ParcelEntity parcel) {
        switch (parcel.status) {
            case COLLECTED -> {
                // Booking cost nothing, so they first hear from us once we really have a parcel for them.
                if (parcel.feePayer == FeePayer.RECIPIENT) {
                    recipientNotifier.onTheWay(parcel);
                }
            }
            case OUT_FOR_DELIVERY -> {
                // On its way to a pickup point there is nothing for the recipient to do yet.
                if (parcel.pickupPointId == null) {
                    recipientNotifier.outForDelivery(parcel);
                }
            }
            case READY_FOR_PICKUP -> {
                if (parcel.pickupPointId != null) {
                    recipientNotifier.readyForPickup(parcel, pickupPointRepository.findById(parcel.pickupPointId));
                }
            }
            case DELIVERED -> recipientNotifier.delivered(parcel);
            default -> {
                // Steps inside our network are on the tracking page.
            }
        }
    }

    /** A driver who drove between cities and then finished the trip is paid for both parts. */
    private void payForDelivery(ParcelEntity parcel) {
        if (parcel.isBetweenCities()) {
            payDriver(parcel, EarningsLeg.LONG_TRIP, earningsPerLongTrip);
        }
        if (!parcel.isBetweenCities() || parcel.pickupPointId == null) {
            payDriver(parcel, EarningsLeg.DELIVERY, earningsPerDelivery);
        }
    }

    private void payDriver(ParcelEntity parcel, EarningsLeg leg, BigDecimal amount) {
        if (driverEarningsRepository.isPaid(parcel.id, leg)) {
            return;
        }
        DriverEarningsEntity earnings = new DriverEarningsEntity();
        earnings.driverId = parcel.driverId;
        earnings.parcelId = parcel.id;
        earnings.leg = leg;
        earnings.amountKes = amount;
        driverEarningsRepository.persist(earnings);
    }

    private void recordHistory(ParcelEntity parcel, UUID changedBy, String note) {
        ParcelStatusHistoryEntity history = new ParcelStatusHistoryEntity();
        history.parcelId = parcel.id;
        history.status = parcel.status;
        history.changedBy = changedBy;
        history.note = note;
        historyRepository.persist(history);
    }

    private String trackUrl(String trackingId) {
        return frontendBaseUrl + "/sender/track/" + trackingId;
    }

    private String generateTrackingId() {
        String candidate;
        do {
            StringBuilder sb = new StringBuilder("LGS-");
            for (int i = 0; i < 6; i++) {
                sb.append(TRACKING_ALPHABET.charAt(random.nextInt(TRACKING_ALPHABET.length())));
            }
            candidate = sb.toString();
        } while (parcelRepository.existsByTrackingId(candidate));
        return candidate;
    }
}
