package com.logisights.driver.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record DriverEarningsSummaryDto(
        UUID driverId,
        boolean available,
        BigDecimal totalEarningsKes,
        long completedDeliveries,
        long deliveredToday,
        BigDecimal cashHeldKes
) {
}
