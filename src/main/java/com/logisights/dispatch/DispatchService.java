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

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives parcels to drivers: paid ones to collect, and ones from another city to take over on arrival.
 * A driver qualifies when they are online, work in the city where the parcel is and have room. The one with
 * the fewest open parcels gets it, and between equals the one who has waited longest since their last parcel.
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

    @ConfigProperty(name = "dispatch.collect-within", defaultValue = "2h")
    Duration collectWithin;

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

    /**
     * Takes back parcels nobody came for, most likely because the driver forgot to go offline.
     * Admins hear about the ones no other driver can take.
     */
    @Scheduled(every = "${dispatch.check-uncollected-every:5m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void takeBackUncollected() {
        Instant assignedBefore = Instant.now().minus(collectWithin);
        List<UUID> taken = QuarkusTransaction.requiringNew()
                .call(() -> parcelRepository.uncollectedSince(assignedBefore)).stream()
                .filter(id -> QuarkusTransaction.requiringNew().call(() -> takeBack(id, assignedBefore)))
                .toList();
        if (taken.isEmpty()) {
            return;
        }
        assignWaitingNow();
        QuarkusTransaction.requiringNew().run(() -> parcelRepository.allById(taken).stream()
                .filter(ParcelEntity::waitsForDriver)
                .forEach(inboxService::nobodyCollected));
    }

    private boolean takeBack(UUID parcelId, Instant assignedBefore) {
        ParcelEntity parcel = parcelRepository.lockById(parcelId).orElseThrow();
        boolean isCollection = parcel.status == ParcelStatus.PENDING;
        UUID driverId = isCollection ? parcel.driverId : parcel.nextDriverId;
        if (driverId == null || parcel.assignedAt == null || !parcel.assignedAt.isBefore(assignedBefore)) {
            // Collected or given to someone else a moment ago.
            return false;
        }
        if (isCollection) {
            parcel.driverId = null;
        } else {
            parcel.nextDriverId = null;
        }
        parcel.assignedAt = null;
        parcel.autoAssigned = false;
        userRepository.lockDriver(driverId).ifPresent(driver -> driver.available = false);
        inboxService.takenBack(parcel, driverId);
        return true;
    }

    /** Records who should collect or take over a locked parcel, and tells them. */
    public void give(ParcelEntity parcel, UserEntity driver, boolean automatic) {
        boolean isCollection = parcel.status == ParcelStatus.PENDING;
        UUID previousDriverId = isCollection ? parcel.driverId : parcel.nextDriverId;
        if (isCollection) {
            parcel.driverId = driver.id;
        } else {
            parcel.nextDriverId = driver.id;
        }
        parcel.assignedAt = Instant.now();
        parcel.autoAssigned = automatic;
        mailSender.sendDriverAssigned(driver.email, driver.name, parcel.trackingId, parcel.destinationAddress);
        inboxService.assigned(parcel, driver.id, previousDriverId);
    }

    /** Returns false when trying more parcels from the same city is pointless. */
    private boolean assign(UUID parcelId) {
        if (!settings().autoAssign) {
            return false;
        }
        ParcelEntity parcel = parcelRepository.lockById(parcelId).orElse(null);
        if (parcel == null || !parcel.waitsForDriver()) {
            // An admin got there first.
            return true;
        }
        Optional<UserEntity> driver = nextDriver(parcel.status == ParcelStatus.PENDING ? parcel.originCity : parcel.city, parcel);
        driver.ifPresent(found -> give(parcel, found, true));
        return driver.isPresent();
    }

    private Optional<UserEntity> nextDriver(ParcelCity city, ParcelEntity parcel) {
        var online = userRepository.lockOnlineDrivers(city);
        if (online.isEmpty()) {
            return Optional.empty();
        }
        // Counted only now that the drivers are locked, so the numbers cannot change under us.
        Map<UUID, Long> open = parcelRepository.countOpenByDriver();
        Map<UUID, Instant> lastAssigned = parcelRepository.lastAssignedByDriver();
        return online.stream()
                // The driver who brought it needs a colleague, not a message to themselves.
                .filter(driver -> !driver.id.equals(parcel.driverId))
                .filter(driver -> open.getOrDefault(driver.id, 0L) < maxOpenParcels)
                .min(Comparator.comparing((UserEntity driver) -> open.getOrDefault(driver.id, 0L))
                        .thenComparing(driver -> lastAssigned.getOrDefault(driver.id, Instant.EPOCH)));
    }

    private DispatchSettingsEntity settings() {
        return entityManager.find(DispatchSettingsEntity.class, DispatchSettingsEntity.ID);
    }
}
