package com.logisights.admin.dto;

import com.logisights.common.ParcelCity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record SavePickupPointRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 512) String address,
        @NotNull ParcelCity city,
        UUID staffUserId
) {
}
