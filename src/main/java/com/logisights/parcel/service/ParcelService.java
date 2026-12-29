package com.logisights.parcel.service;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.ParcelStatus;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.driver.entity.DriverEarningsEntity;
import com.logisights.driver.repository.DriverEarningsRepository;
import com.logisights.notification.MailSender;
import com.logisights.parcel.dto.BookParcelRequest;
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

    @ConfigProperty(name = "driver.earnings-per-delivery-kes")
    BigDecimal earningsPerDelivery;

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
        parcel.costKes = pricingService.computeCost(request.weightKg());
        parcel.status = ParcelStatus.PENDING;
        parcelRepository.persist(parcel);
        recordHistory(parcel, senderId, "Parcel booked");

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

    public List<ParcelDto> listForSender(UUID senderId) {
        return parcelRepository.findBySender(senderId).stream().map(ParcelDto::from).toList();
    }

    public List<ParcelDto> listForDriver(UUID driverId) {
        return parcelRepository.findByDriver(driverId).stream().map(ParcelDto::from).toList();
    }

    @Transactional
    public ParcelDto updateByDriver(UUID parcelId, UUID driverId, UpdateStatusRequest request) {
        ParcelEntity parcel = lock(parcelId);
        if (!driverId.equals(parcel.driverId)) {
            throw ApiException.forbidden("You are not assigned to this parcel");
        }
        if (request.status() == ParcelStatus.READY_FOR_PICKUP) {
            throw ApiException.forbidden("The pickup point checks this parcel in");
        }
        if (request.status() == ParcelStatus.DELIVERED && parcel.pickupPointId != null) {
            throw ApiException.conflict("This parcel goes to a pickup point, which hands it to the recipient");
        }
        return ParcelDto.from(changeStatus(parcel, driverId, request.status(), request.note()));
    }

    @Transactional
    public ParcelDto updateByAdmin(UUID parcelId, UUID adminId, UpdateStatusRequest request) {
        return ParcelDto.from(changeStatus(lock(parcelId), adminId, request.status(), request.note()));
    }

    /** Moves a locked parcel to its next status. Callers decide first whether this person may do it. */
    public ParcelEntity changeStatus(ParcelEntity parcel, UUID actorId, ParcelStatus next, String note) {
        if (!parcel.status.next().contains(next)) {
            throw ApiException.conflict("A parcel that is " + parcel.status.label()
                    + " cannot become " + next.label());
        }
        if (next == ParcelStatus.COLLECTED && parcel.paidAt == null) {
            throw ApiException.conflict("This parcel has not been paid for");
        }
        if (next == ParcelStatus.COLLECTED && parcel.driverId == null) {
            throw ApiException.conflict("Assign a driver before collection");
        }
        if (next == ParcelStatus.FAILED && (note == null || note.isBlank())) {
            throw ApiException.badRequest("Give a reason when a delivery fails");
        }

        parcel.status = next;
        recordHistory(parcel, actorId, note);
        if (next == ParcelStatus.DELIVERED && parcel.driverId != null) {
            awardDriverEarnings(parcel);
        }
        notifySenderOfStatusChange(parcel, note);
        return parcel;
    }

    @Transactional
    public ParcelDto assignDriver(UUID parcelId, UUID driverId) {
        ParcelEntity parcel = lock(parcelId);
        UserEntity driver = userRepository.findByIdOptional(driverId)
                .filter(user -> user.role == UserRole.DRIVER)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        if (driver.status != UserStatus.ACTIVE) {
            throw ApiException.conflict("This driver's account is suspended");
        }
        if (parcel.status != ParcelStatus.PENDING) {
            throw ApiException.conflict("A driver already has this parcel");
        }
        if (parcel.paidAt == null) {
            throw ApiException.conflict("This parcel has not been paid for");
        }

        if (!driverId.equals(parcel.driverId)) {
            parcel.driverId = driverId;
            mailSender.sendDriverAssigned(driver.email, driver.name, parcel.trackingId, parcel.destinationAddress);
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
        return true;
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
                    case DRIVER -> userId.equals(parcel.driverId);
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

    private void awardDriverEarnings(ParcelEntity parcel) {
        DriverEarningsEntity earnings = new DriverEarningsEntity();
        earnings.driverId = parcel.driverId;
        earnings.parcelId = parcel.id;
        earnings.amountKes = earningsPerDelivery;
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
