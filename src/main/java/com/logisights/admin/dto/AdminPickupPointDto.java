package com.logisights.admin.dto;

import com.logisights.common.ParcelCity;

import java.util.UUID;

public record AdminPickupPointDto(
        UUID id,
        String name,
        String address,
        ParcelCity city,
        UUID staffUserId,
        String staffName
) {
}
