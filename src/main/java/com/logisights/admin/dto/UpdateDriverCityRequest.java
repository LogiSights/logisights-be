package com.logisights.admin.dto;

import com.logisights.common.ParcelCity;
import jakarta.validation.constraints.NotNull;

public record UpdateDriverCityRequest(@NotNull ParcelCity city) {
}
