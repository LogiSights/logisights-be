package com.logisights.admin.dto;

import java.math.BigDecimal;
import com.logisights.common.ParcelCity;

import java.util.UUID;

public record AdminDriverDto(UUID id, String name, String phone, ParcelCity baseCity, boolean available,
                             long openParcels, BigDecimal cashHeldKes) {
}
