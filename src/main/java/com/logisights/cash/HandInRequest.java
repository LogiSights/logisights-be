package com.logisights.cash;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** The amount is what the admin counted, so cash collected in the meantime is not confirmed by accident. */
public record HandInRequest(@NotNull UUID userId, @NotNull @Positive BigDecimal amountKes) {
}
