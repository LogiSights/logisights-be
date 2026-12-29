package com.logisights.pickup.dto;

import com.logisights.common.ParcelCity;
import com.logisights.pickup.entity.PickupPointEntity;

import java.util.UUID;

public record PickupPointDto(UUID id, String name, String address, ParcelCity city) {

    public static PickupPointDto from(PickupPointEntity e) {
        return new PickupPointDto(e.id, e.name, e.address, e.city);
    }
}
