package com.logisights.cash;

import com.logisights.common.UserRole;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CashOverviewDto(List<Holder> holders, List<Payout> payouts) {

    /** A driver or pickup agent with cash to hand in. */
    public record Holder(UUID userId, String name, String phone, UserRole role, BigDecimal heldKes, int parcels) {
    }

    /** A sender we owe. Only {@code readyKes} has reached us and can be sent. */
    public record Payout(UUID senderId, String name, String phone, BigDecimal readyKes, BigDecimal waitingKes) {
    }
}
