package com.logisights.parcel.dto;

import com.logisights.common.ParcelStatus;
import com.logisights.parcel.entity.ParcelStatusHistoryEntity;

import java.time.Instant;

public record ParcelHistoryDto(ParcelStatus status, String note, Instant createdAt) {

    public static ParcelHistoryDto from(ParcelStatusHistoryEntity e) {
        return new ParcelHistoryDto(e.status, e.note, e.createdAt);
    }
}
