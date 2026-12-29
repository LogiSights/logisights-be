package com.logisights.pickup.dto;

import java.math.BigDecimal;
public record PickupSummaryDto(long awaitingPickup, long checkedInToday, long checkedOutToday,
                               BigDecimal cashHeldKes) {
}
