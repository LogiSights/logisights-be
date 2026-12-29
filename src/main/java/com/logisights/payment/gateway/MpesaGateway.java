package com.logisights.payment.gateway;

public interface MpesaGateway {

    /** Sends the payment prompt and returns the reference the result will arrive under. */
    String request(StkPush push);
}
