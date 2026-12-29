package com.logisights.cash;

import java.math.BigDecimal;

/** What we owe a sender for goods. {@code waitingKes} is still with the driver or agent who collected it. */
public record OwedDto(BigDecimal readyKes, BigDecimal waitingKes, BigDecimal paidOutKes) {
}
