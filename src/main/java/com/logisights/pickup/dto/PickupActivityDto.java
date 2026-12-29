package com.logisights.pickup.dto;

import com.logisights.common.PickupActivityAction;
import com.logisights.pickup.entity.PickupActivityLogEntity;

import java.time.Instant;
import java.util.UUID;

public record PickupActivityDto(
        UUID id,
        String trackingId,
        PickupActivityAction action,
        String staffName,
        Instant createdAt
) {
    public static PickupActivityDto from(PickupActivityLogEntity e, String trackingId, String staffName) {
        return new PickupActivityDto(e.id, trackingId, e.action, staffName, e.createdAt);
    }
}
