package com.logisights.pickup.repository;

import com.logisights.common.PickupActivityAction;
import com.logisights.pickup.entity.PickupActivityLogEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class PickupActivityLogRepository implements PanacheRepositoryBase<PickupActivityLogEntity, UUID> {

    public List<PickupActivityLogEntity> findRecent(Collection<UUID> pickupPointIds, int limit) {
        return pickupPointIds.isEmpty() ? List.of() : find("pickupPointId in ?1",
                Sort.descending("createdAt"), pickupPointIds).page(0, limit).list();
    }

    public long countSince(Collection<UUID> pickupPointIds, PickupActivityAction action, Instant since) {
        return pickupPointIds.isEmpty() ? 0 : count("pickupPointId in ?1 and action = ?2 and createdAt >= ?3",
                pickupPointIds, action, since);
    }
}
