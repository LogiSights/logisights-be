package com.logisights.cash;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record PayoutRequest(
        @NotNull UUID senderId,
        @NotNull @Positive BigDecimal amountKes,
        @NotBlank(message = "Enter the M-Pesa code or bank reference") @Size(max = 64) String reference
) {
}
