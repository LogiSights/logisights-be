package com.logisights.intelligence.dto;

import com.logisights.parcel.dto.ParcelDto;

import java.time.Instant;
import java.util.List;

public record FlaggedParcelDto(ParcelDto parcel, String senderName, List<String> reasons, Instant flaggedAt) {
}
