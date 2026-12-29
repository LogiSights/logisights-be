package com.logisights.admin.dto;

import com.logisights.parcel.dto.ParcelDto;

public record AdminParcelDto(ParcelDto parcel, String senderName, String driverName, boolean autoAssigned) {
}
