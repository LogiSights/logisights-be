package com.logisights.pickup.dto;

import java.math.BigDecimal;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.pickup.entity.PickupInventoryEntity;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record PickupInventoryDto(
        UUID id,
        UUID pickupPointId,
        String trackingId,
        String recipientName,
        String recipientPhone,
        Instant dateArrived,
        long daysWaiting,
        BigDecimal toCollectKes
) {
    public static PickupInventoryDto from(PickupInventoryEntity e, ParcelEntity parcel) {
        return new PickupInventoryDto(e.id, e.pickupPointId, parcel.trackingId, parcel.recipientName,
                parcel.recipientPhone, e.dateArrived, Duration.between(e.dateArrived, Instant.now()).toDays(),
                parcel.toCollectKes());
    }
}
