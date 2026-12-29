package com.logisights.notification.inbox;

import java.math.BigDecimal;
import com.logisights.common.Money;
import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.pickup.repository.PickupPointRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Tells people inside the app what changed or what waits for them. Notifications are saved in the
 * same transaction as the change, so they never describe something that did not happen.
 */
@ApplicationScoped
public class InboxService {

    private static final int MAX_SIZE = 100;
    private static final Duration KEEP = Duration.ofDays(90);

    @Inject
    NotificationRepository repository;

    @Inject
    UserRepository userRepository;

    @Inject
    PickupPointRepository pickupPointRepository;

    @Transactional
    public InboxDto list(UUID userId, boolean unreadOnly, NotificationType type, int size) {
        var items = repository.latest(userId, unreadOnly, type, Math.clamp(size, 1, MAX_SIZE)).stream()
                .map(NotificationDto::from).toList();
        return new InboxDto(repository.countUnread(userId), items);
    }

    @Transactional
    public void markRead(UUID userId, UUID id) {
        repository.markRead(userId, id);
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return repository.markAllRead(userId);
    }

    @Scheduled(cron = "0 30 3 * * ?", timeZone = "Africa/Nairobi")
    @Transactional
    void deleteOld() {
        repository.delete("createdAt < ?1", Instant.now().minus(KEEP));
    }

    public void accountToApprove(UserEntity user) {
        tellAdmins("Approve " + user.name + "?", "Registered as a "
                + (user.role == UserRole.DRIVER ? "driver in " + name(user.baseCity) : "pickup agent")
                + ". They cannot sign in until you decide.", "/admin/users");
    }

    public void paid(ParcelEntity parcel) {
        tell(parcel.senderId, NotificationType.PAYMENT, "Payment received for " + parcel.trackingId,
                Money.ksh(parcel.costKes) + ". We are finding a driver to collect it.",
                senderLink(parcel));
    }

    public void paymentFailed(ParcelEntity parcel) {
        tell(parcel.senderId, NotificationType.ACTION, "Payment for " + parcel.trackingId + " did not go through",
                "The parcel stays booked. Pay again to have it collected.", senderLink(parcel));
    }

    public void assigned(ParcelEntity parcel, UUID driverId, UUID previousDriverId) {
        String weight = parcel.weightKg.stripTrailingZeros().toPlainString() + " kg.";
        if (parcel.status == ParcelStatus.ARRIVED) {
            tell(driverId, NotificationType.ACTION, "Take over " + parcel.trackingId,
                    "It has arrived in " + name(parcel.city) + ". Meet the driver who has it. " + weight, "/driver");
            tell(parcel.driverId, NotificationType.ACTION, "Hand over " + parcel.trackingId,
                    "A driver in " + name(parcel.city) + " takes it from here. Call them to meet.", "/driver");
        } else {
            tell(driverId, NotificationType.ACTION, "Collect " + parcel.trackingId,
                    name(parcel.originCity) + " to " + name(parcel.city) + ", " + weight, "/driver");
        }
        if (previousDriverId != null) {
            tell(previousDriverId, NotificationType.UPDATE, parcel.trackingId + " went to another driver",
                    "You no longer need to collect it.", "/driver");
        }
    }

    public void cashHandedIn(UserEntity holder, BigDecimal amount) {
        tell(holder.id, NotificationType.PAYMENT, "We received your " + Money.ksh(amount), "Your cash is settled.",
                holder.role == UserRole.PICKUP ? "/pickup" : "/driver");
    }

    public void paidOut(UUID senderId, BigDecimal amount, String reference) {
        tell(senderId, NotificationType.PAYMENT, "We sent you " + Money.ksh(amount),
                "For goods we delivered. Reference " + reference + ".", "/sender");
    }

    public void takenOver(ParcelEntity parcel, UUID previousDriverId) {
        tell(previousDriverId, NotificationType.UPDATE, parcel.trackingId + " was handed over",
                "Your part of the trip is done and paid.", "/driver");
    }

    public void takenBack(ParcelEntity parcel, UUID driverId) {
        tell(driverId, NotificationType.ACTION, parcel.trackingId + " is no longer yours",
                "It was not collected in time, so you are now offline. Go online when you can take parcels again.",
                "/driver");
    }

    public void nobodyCollected(ParcelEntity parcel) {
        boolean isCollection = parcel.status == ParcelStatus.PENDING;
        tellAdmins("Nobody has collected " + parcel.trackingId,
                "The driver did not come. Choose another driver in "
                        + name(isCollection ? parcel.originCity : parcel.city) + ".", "/admin/parcels");
    }

    public void unusualBooking(ParcelEntity parcel, String reason) {
        tellAdmins("Check booking " + parcel.trackingId, reason + ".", "/admin/parcels");
    }

    public void statusChanged(ParcelEntity parcel, String note) {
        String id = parcel.trackingId;
        String city = name(parcel.city);
        switch (parcel.status) {
            case COLLECTED -> tellSender(parcel, "We have collected " + id, "It is on its way to " + city + ".");
            case ARRIVED -> tellSender(parcel, id + " has arrived in " + city, "A driver there takes it to the door.");
            case OUT_FOR_DELIVERY -> {
                tellSender(parcel, id + " is out for delivery", "It is on the last stretch in " + city + ".");
                tellPickupAgent(parcel);
            }
            case READY_FOR_PICKUP -> tellSender(parcel, id + " is ready for pickup",
                    parcel.recipientName + " can collect it with the PIN.");
            case DELIVERED -> tellSender(parcel, id + " was delivered", "Handed to " + parcel.recipientName + "."
                    + (parcel.goodsAmountKes.signum() == 0 ? ""
                    : " We collected " + Money.ksh(parcel.goodsAmountKes) + " for your goods and will send it to you."));
            case FAILED -> {
                tellSender(parcel, "We could not deliver " + id, note);
                tellAdmins("Delivery problem with " + id, note, "/admin/parcels");
            }
            default -> {
                // Moving between cities is on the tracking page.
            }
        }
    }

    private void tellPickupAgent(ParcelEntity parcel) {
        if (parcel.pickupPointId == null) {
            return;
        }
        UUID agent = pickupPointRepository.findById(parcel.pickupPointId).staffUserId;
        if (agent != null) {
            tell(agent, NotificationType.UPDATE, parcel.trackingId + " is coming to your point",
                    "For " + parcel.recipientName + ". Check it in when it arrives.", "/pickup");
        }
    }

    private void tellSender(ParcelEntity parcel, String title, String body) {
        tell(parcel.senderId, NotificationType.UPDATE, title, body, senderLink(parcel));
    }

    private void tellAdmins(String title, String body, String link) {
        userRepository.list("role = ?1 and status = ?2", UserRole.ADMIN, UserStatus.ACTIVE)
                .forEach(admin -> tell(admin.id, NotificationType.ACTION, title, body, link));
    }

    private void tell(UUID userId, NotificationType type, String title, String body, String link) {
        NotificationEntity notification = new NotificationEntity();
        notification.userId = userId;
        notification.type = type;
        notification.title = title;
        notification.body = body;
        notification.link = link;
        repository.persist(notification);
    }

    private static String senderLink(ParcelEntity parcel) {
        return "/sender/track/" + parcel.trackingId;
    }

    private static String name(ParcelCity city) {
        return city.name().charAt(0) + city.name().substring(1).toLowerCase(Locale.ROOT);
    }
}
