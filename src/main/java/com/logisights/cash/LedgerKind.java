package com.logisights.cash;

/** Each debt has the entry that settles it. {@code user_id} is who holds the cash, or who is owed the money. */
public enum LedgerKind {
    CASH_COLLECTED, CASH_HANDED_IN, GOODS_OWED, GOODS_PAID_OUT
}
