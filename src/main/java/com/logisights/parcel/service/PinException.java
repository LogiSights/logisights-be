package com.logisights.parcel.service;

import com.logisights.common.ApiException;
import jakarta.ws.rs.core.Response;

import java.time.Duration;

/** Transactions must commit when this is thrown, or the count of wrong tries would be lost. */
public class PinException extends ApiException {

    private PinException(Response.Status status, String message) {
        super(status, message);
    }

    static PinException missing() {
        return new PinException(Response.Status.BAD_REQUEST, "Ask the recipient for the delivery PIN");
    }

    static PinException wrong(int triesLeft) {
        return new PinException(Response.Status.BAD_REQUEST, "Wrong PIN. "
                + (triesLeft == 1 ? "1 try left" : triesLeft + " tries left"));
    }

    static PinException locked(Duration remaining) {
        long minutes = Math.max(1, remaining.plusSeconds(59).toMinutes());
        return new PinException(Response.Status.TOO_MANY_REQUESTS, "Too many wrong PINs. Try again in "
                + (minutes == 1 ? "1 minute" : minutes + " minutes"));
    }
}
