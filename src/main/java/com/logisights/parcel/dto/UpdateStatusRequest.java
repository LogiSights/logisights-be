package com.logisights.parcel.dto;

import com.logisights.common.ParcelStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateStatusRequest(
        @NotNull ParcelStatus status,
        String note,
        /* Required when a driver marks a parcel delivered. */
        String pin,
        /* The recipient paid what they owe in cash. */
        boolean cashReceived
) {
}
