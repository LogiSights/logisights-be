package com.logisights.pickup.dto;

import com.logisights.common.PickupActivityAction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record RecordActivityRequest(
        @NotBlank String trackingId,
        @NotNull PickupActivityAction action,
        /* Required to hand a parcel over. */
        String pin,
        /* The recipient paid what they owe in cash. */
        boolean cashReceived
) {
}
