package com.logisights.pickup.repository;

import com.logisights.common.PickupItemStatus;
import com.logisights.pickup.entity.PickupInventoryEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class PickupInventoryRepository implements PanacheRepositoryBase<PickupInventoryEntity, UUID> {

    public List<PickupInventoryEntity> findWaiting(Collection<UUID> pickupPointIds) {
        return pickupPointIds.isEmpty() ? List.of() : list("pickupPointId in ?1 and status = ?2",
                Sort.ascending("dateArrived"), pickupPointIds, PickupItemStatus.AWAITING_PICKUP);
    }

    public Optional<PickupInventoryEntity> findWaitingParcel(UUID parcelId) {
        return find("parcelId = ?1 and status = ?2", parcelId, PickupItemStatus.AWAITING_PICKUP).firstResultOptional();
    }
}
