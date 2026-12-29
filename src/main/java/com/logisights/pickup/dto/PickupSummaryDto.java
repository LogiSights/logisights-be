package com.logisights.pickup.dto;

public record PickupSummaryDto(long awaitingPickup, long checkedInToday, long checkedOutToday) {
}
