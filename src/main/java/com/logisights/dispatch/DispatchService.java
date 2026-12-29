package com.logisights.dispatch;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.AfterCommit;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.notification.MailSender;
import com.logisights.notification.inbox.InboxService;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives paid parcels to drivers. A driver qualifies when they are online, collect in the parcel's
 * origin city and have room. The one with the fewest open parcels gets it, and between equals the
 * one who has waited longest since their last parcel.
 */
@ApplicationScoped
public class DispatchService {

    private static final int BATCH = 50;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    EntityManager entityManager;

    @Inject
    MailSender mailSender;

    @Inject
    InboxService inboxService;

    @Inject
    AfterCommit afterCommit;

    @ConfigProperty(name = "dispatch.max-open-parcels", defaultValue = "10")
    int maxOpenParcels;

    @Transactional
    public DispatchDto status() {
        return new DispatchDto(settings().autoAssign, maxOpenParcels, parcelRepository.countWaitingForDriver());
    }

    @Transactional
    public DispatchDto setAutoAssign(boolean autoAssign) {
        settings().autoAssign = autoAssign;
        assignSoon();
        return status();
    }

    /** Call after anything that could let a waiting parcel move: a payment, or a driver becoming free. */
    public void assignSoon() {
        afterCommit.run("driver assignment", this::assignWaitingNow);
    }

    /** Also runs on a timer, because a driver gets room again whenever they finish a delivery. */
    @Scheduled(every = "${dispatch.retry-every:30s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void assignWaitingNow() {
        for (ParcelCity city : ParcelCity.values()) {
            for (UUID parcelId : QuarkusTransaction.requiringNew()
                    .call(() -> parcelRepository.waitingForDriver(city, BATCH))) {
                if (!QuarkusTransaction.requiringNew().call(() -> assign(parcelId))) {
                    break;
                }
            }
        }
    }

    /** Records who has a locked parcel, and tells them. */
    public void give(ParcelEntity parcel, UserEntity driver, boolean automatic) {
        UUID previousDriverId = parcel.driverId;
        parcel.driverId = driver.id;
        parcel.assignedAt = Instant.now();
        parcel.autoAssigned = automatic;
        mailSender.sendDriverAssigned(driver.email, driver.name, parcel.trackingId, parcel.destinationAddress);
        inboxService.assigned(parcel, previousDriverId);
    }

    /** Returns false when trying more parcels from the same city is pointless. */
    private boolean assign(UUID parcelId) {
        if (!settings().autoAssign) {
            return false;
        }
        ParcelEntity parcel = parcelRepository.lockById(parcelId).orElse(null);
        if (parcel == null || parcel.driverId != null || parcel.status != ParcelStatus.PENDING) {
            // An admin got there first.
            return true;
        }
        Optional<UserEntity> driver = nextDriver(parcel.originCity);
        driver.ifPresent(found -> give(parcel, found, true));
        return driver.isPresent();
    }

    private Optional<UserEntity> nextDriver(ParcelCity city) {
        var online = userRepository.lockOnlineDrivers(city);
        if (online.isEmpty()) {
            return Optional.empty();
        }
        // Counted only now that the drivers are locked, so the numbers cannot change under us.
        Map<UUID, Long> open = parcelRepository.countOpenByDriver();
        Map<UUID, Instant> lastAssigned = parcelRepository.lastAssignedByDriver();
        return online.stream()
                .filter(driver -> open.getOrDefault(driver.id, 0L) < maxOpenParcels)
                .min(Comparator.comparing((UserEntity driver) -> open.getOrDefault(driver.id, 0L))
                        .thenComparing(driver -> lastAssigned.getOrDefault(driver.id, Instant.EPOCH)));
    }

    private DispatchSettingsEntity settings() {
        return entityManager.find(DispatchSettingsEntity.class, DispatchSettingsEntity.ID);
    }
}
