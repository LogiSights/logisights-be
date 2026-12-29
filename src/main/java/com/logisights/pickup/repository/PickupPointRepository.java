package com.logisights.pickup.repository;

import io.quarkus.panache.common.Sort;
import com.logisights.common.ParcelCity;
import com.logisights.pickup.entity.PickupPointEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class PickupPointRepository implements PanacheRepositoryBase<PickupPointEntity, UUID> {

    public List<PickupPointEntity> findByStaff(UUID staffUserId) {
        return list("staffUserId", staffUserId);
    }

    public List<PickupPointEntity> findByCity(ParcelCity city) {
        return city == null ? listAll(Sort.by("name")) : list("city", Sort.by("name"), city);
    }

    public boolean isStaffedBy(UUID pickupPointId, UUID staffUserId) {
        return count("id = ?1 and staffUserId = ?2", pickupPointId, staffUserId) > 0;
    }
}
