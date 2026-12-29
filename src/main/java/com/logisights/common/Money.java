package com.logisights.common;

import java.math.BigDecimal;
import java.util.Locale;

public final class Money {

    private Money() {
    }

    /** An amount as people read it, like Ksh 1,500. */
    public static String ksh(BigDecimal amount) {
        boolean isWhole = amount.stripTrailingZeros().scale() <= 0;
        return String.format(Locale.ENGLISH, isWhole ? "Ksh %,.0f" : "Ksh %,.2f", amount);
    }
}
