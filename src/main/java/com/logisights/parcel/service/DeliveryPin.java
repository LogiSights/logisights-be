package com.logisights.parcel.service;

import com.logisights.parcel.entity.ParcelEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;

/**
 * Proves the parcel reached its recipient: only the sender and the recipient know the PIN,
 * and a driver or pickup agent has to be told it. It is stored readable because the sender
 * must be able to look it up, so it must never appear in anything staff can see.
 */
final class DeliveryPin {

    static final int MAX_ATTEMPTS = 5;
    static final Duration LOCK = Duration.ofMinutes(15);

    private static final SecureRandom RANDOM = new SecureRandom();

    private DeliveryPin() {
    }

    static String generate() {
        return "%06d".formatted(RANDOM.nextInt(1_000_000));
    }

    /** Checks the PIN on a locked parcel and counts wrong tries. */
    static void verify(ParcelEntity parcel, String pin, Instant now) {
        if (parcel.pinLockedUntil != null && now.isBefore(parcel.pinLockedUntil)) {
            throw PinException.locked(Duration.between(now, parcel.pinLockedUntil));
        }
        if (pin == null || pin.isBlank()) {
            throw PinException.missing();
        }
        if (matches(parcel.deliveryPin, pin.trim())) {
            parcel.pinFailedAttempts = 0;
            parcel.pinLockedUntil = null;
            return;
        }
        parcel.pinFailedAttempts++;
        if (parcel.pinFailedAttempts >= MAX_ATTEMPTS) {
            parcel.pinFailedAttempts = 0;
            parcel.pinLockedUntil = now.plus(LOCK);
            throw PinException.locked(LOCK);
        }
        throw PinException.wrong(MAX_ATTEMPTS - parcel.pinFailedAttempts);
    }

    private static boolean matches(String expected, String given) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
