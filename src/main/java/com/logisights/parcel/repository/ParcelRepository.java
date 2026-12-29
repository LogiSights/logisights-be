package com.logisights.parcel.repository;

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

    public Optional<ParcelEntity> findByTrackingId(String trackingId) {
        return find("trackingId", trackingId).firstResultOptional();
    }

    public List<ParcelEntity> findBySender(UUID senderId) {
        return find("senderId", Sort.descending("createdAt"), senderId).list();
    }

    public List<ParcelEntity> findByDriver(UUID driverId) {
        return find("driverId", Sort.descending("createdAt"), driverId).list();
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

    /** Newest first. {@code needsDriver} keeps only paid parcels nobody has been assigned to. */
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
            conditions.add("driverId is null and paidAt is not null and status = :pending");
            parameters.and("pending", ParcelStatus.PENDING);
        }
        Sort newestFirst = Sort.descending("createdAt");
        return conditions.isEmpty()
                ? findAll(newestFirst)
                : find(String.join(" and ", conditions), newestFirst, parameters);
    }

    /** Paid parcels in this city that nobody has been assigned to, longest waiting first. */
    public List<UUID> waitingForDriver(ParcelCity originCity, int limit) {
        return getEntityManager().createQuery("select p.id from ParcelEntity p where p.originCity = :city "
                        + "and p.driverId is null and p.paidAt is not null and p.status = :pending order by p.paidAt", UUID.class)
                .setParameter("city", originCity)
                .setParameter("pending", ParcelStatus.PENDING)
                .setMaxResults(limit)
                .getResultList();
    }

    public long countWaitingForDriver() {
        return count("driverId is null and paidAt is not null and status = ?1", ParcelStatus.PENDING);
    }

    /** Takes back parcels this driver has not collected yet. */
    public int releaseUncollected(UUID driverId) {
        return update("driverId = null, assignedAt = null, autoAssigned = false where driverId = ?1 and status = ?2",
                driverId, ParcelStatus.PENDING);
    }

    public Map<UUID, Instant> lastAssignedByDriver() {
        Map<UUID, Instant> last = new HashMap<>();
        getEntityManager().createQuery("select p.driverId, max(p.assignedAt) from ParcelEntity p "
                        + "where p.driverId is not null and p.assignedAt is not null group by p.driverId", Object[].class)
                .getResultList()
                .forEach(row -> last.put((UUID) row[0], (Instant) row[1]));
        return last;
    }

    public Map<UUID, Long> countOpenByDriver() {
        Map<UUID, Long> counts = new HashMap<>();
        getEntityManager().createQuery("select p.driverId, count(p) from ParcelEntity p "
                        + "where p.driverId is not null and p.status not in (:closed) group by p.driverId", Object[].class)
                .setParameter("closed", List.of(ParcelStatus.DELIVERED, ParcelStatus.FAILED))
                .getResultList()
                .forEach(row -> counts.put((UUID) row[0], (Long) row[1]));
        return counts;
    }
}
