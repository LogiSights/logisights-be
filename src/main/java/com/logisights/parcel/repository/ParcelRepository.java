package com.logisights.parcel.repository;

import java.util.stream.Collectors;
import java.math.BigDecimal;
import com.logisights.common.FeePayer;
import java.util.Map;
import java.util.HashMap;
import java.time.Instant;
import java.util.ArrayList;
import io.quarkus.panache.common.Parameters;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import com.logisights.common.ParcelCity;
import java.util.Collection;
import jakarta.persistence.LockModeType;
import com.logisights.common.ParcelStatus;
import com.logisights.parcel.entity.ParcelEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class ParcelRepository implements PanacheRepositoryBase<ParcelEntity, UUID> {

    private static final String WAITS_FOR_COLLECTION = "(status = PENDING and driverId is null and readyAt is not null)";
    private static final String WAITS_FOR_TAKEOVER =
            "(status = ARRIVED and nextDriverId is null and handedOverAt is null)";
    private static final String NEEDS_DRIVER = "(" + WAITS_FOR_COLLECTION + " or " + WAITS_FOR_TAKEOVER + ")";

    public Optional<ParcelEntity> findByTrackingId(String trackingId) {
        return find("trackingId", trackingId).firstResultOptional();
    }

    public List<ParcelEntity> findBySender(UUID senderId) {
        return find("senderId", Sort.descending("createdAt"), senderId).list();
    }

    /** Includes parcels this driver should take over. */
    public List<ParcelEntity> findByDriver(UUID driverId) {
        return find("driverId = ?1 or nextDriverId = ?1", Sort.descending("createdAt"), driverId).list();
    }

    public boolean existsByTrackingId(String trackingId) {
        return count("trackingId", trackingId) > 0;
    }

    public long countBySenderSince(UUID senderId, Instant since) {
        return count("senderId = ?1 and createdAt > ?2", senderId, since);
    }

    /** Leaves updatedAt alone, since nothing happened to the parcel itself. */
    public void setEstimate(UUID id, Instant from, Instant to) {
        update("estimatedFrom = ?1, estimatedTo = ?2 where id = ?3", from, to, id);
    }

    /** Locks the row, so two people cannot change the same parcel at once. */
    public Optional<ParcelEntity> lockById(UUID id) {
        return findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE);
    }

    public Optional<ParcelEntity> lockByTrackingId(String trackingId) {
        return find("trackingId", trackingId).withLock(LockModeType.PESSIMISTIC_WRITE).firstResultOptional();
    }

    public List<ParcelEntity> allById(Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : list("id in ?1", ids);
    }

    /** Newest first. {@code needsDriver} keeps only parcels that wait for someone to be assigned. */
    public PanacheQuery<ParcelEntity> search(ParcelStatus status, ParcelCity city, boolean needsDriver) {
        List<String> conditions = new ArrayList<>();
        Parameters parameters = new Parameters();
        if (status != null) {
            conditions.add("status = :status");
            parameters.and("status", status);
        }
        if (city != null) {
            conditions.add("city = :city");
            parameters.and("city", city);
        }
        if (needsDriver) {
            conditions.add(NEEDS_DRIVER);
        }
        Sort newestFirst = Sort.descending("createdAt");
        return conditions.isEmpty()
                ? findAll(newestFirst)
                : find(String.join(" and ", conditions), newestFirst, parameters);
    }

    /** Parcels a driver in this city should collect or take over, longest waiting first. */
    public List<UUID> waitingForDriver(ParcelCity driverCity, int limit) {
        return getEntityManager().createQuery("select id from ParcelEntity where (originCity = :city and "
                        + WAITS_FOR_COLLECTION + ") or (city = :city and " + WAITS_FOR_TAKEOVER + ") "
                        + "order by coalesce(readyAt, createdAt)", UUID.class)
                .setParameter("city", driverCity)
                .setMaxResults(limit)
                .getResultList();
    }

    /** What each driver will be paid at the door for parcels they already have or should take over. */
    public Map<UUID, BigDecimal> toCollectByDriver() {
        // A driver who only brings a parcel to another city does not collect anything.
        return list("collectedAt is null and (goodsAmountKes > 0 or feePayer = ?1) and driverId is not null "
                        + "and pickupPointId is null and status not in ?2 "
                        + "and (originCity = city or handedOverAt is not null or nextDriverId is not null)",
                FeePayer.RECIPIENT, List.of(ParcelStatus.DELIVERED, ParcelStatus.FAILED)).stream()
                .collect(Collectors.groupingBy(
                        parcel -> parcel.nextDriverId == null ? parcel.driverId : parcel.nextDriverId,
                        Collectors.reducing(BigDecimal.ZERO, ParcelEntity::toCollectKes, BigDecimal::add)));
    }

    public long countWaitingForDriver() {
        return count(NEEDS_DRIVER);
    }

    /** Parcels whose driver was chosen before this moment and has still not collected or taken them over. */
    public List<UUID> uncollectedSince(Instant assignedBefore) {
        return getEntityManager().createQuery("select id from ParcelEntity where assignedAt < :before and "
                        + "((status = PENDING and driverId is not null) or nextDriverId is not null)", UUID.class)
                .setParameter("before", assignedBefore)
                .getResultList();
    }

    /** Takes back parcels this driver has not collected or taken over yet. */
    public int releaseUncollected(UUID driverId) {
        return update("driverId = null, assignedAt = null, autoAssigned = false where driverId = ?1 and status = ?2",
                driverId, ParcelStatus.PENDING)
                + update("nextDriverId = null, assignedAt = null, autoAssigned = false where nextDriverId = ?1", driverId);
    }

    public Map<UUID, Instant> lastAssignedByDriver() {
        Map<UUID, Instant> last = new HashMap<>();
        getEntityManager().createQuery("select coalesce(p.nextDriverId, p.driverId), max(p.assignedAt) "
                        + "from ParcelEntity p where p.driverId is not null and p.assignedAt is not null "
                        + "group by coalesce(p.nextDriverId, p.driverId)", Object[].class)
                .getResultList()
                .forEach(row -> last.put((UUID) row[0], (Instant) row[1]));
        return last;
    }

    /** Parcels each driver has, should collect or should take over. */
    public Map<UUID, Long> countOpenByDriver() {
        Map<UUID, Long> counts = new HashMap<>();
        for (String driver : List.of("driverId", "nextDriverId")) {
            getEntityManager().createQuery("select p." + driver + ", count(p) from ParcelEntity p where p." + driver
                            + " is not null and p.status not in (:closed) group by p." + driver, Object[].class)
                    .setParameter("closed", List.of(ParcelStatus.DELIVERED, ParcelStatus.FAILED))
                    .getResultList()
                    .forEach(row -> counts.merge((UUID) row[0], (Long) row[1], Long::sum));
        }
        return counts;
    }
}
