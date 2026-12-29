package com.logisights.payment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

/** Asks for what is owed on delivery. Without a phone number the prompt goes to the recipient's. */
public record CollectRequest(
        @NotNull UUID parcelId,
        @Pattern(regexp = "^254[17]\\d{8}$", message = "Phone must be in format 2547XXXXXXXX or 2541XXXXXXXX")
        String phone
) {
}
