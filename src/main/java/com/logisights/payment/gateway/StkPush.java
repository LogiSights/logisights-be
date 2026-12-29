package com.logisights.payment.gateway;

/** What the customer is asked to pay. The amount is in whole shillings. */
public record StkPush(String phone, long amountKes, String accountReference) {
}
