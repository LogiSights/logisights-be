package com.logisights.common;

import java.util.Set;

public enum ParcelStatus {
    PENDING, COLLECTED, IN_TRANSIT, ARRIVED, OUT_FOR_DELIVERY, READY_FOR_PICKUP, DELIVERED, FAILED;

    /** The statuses a parcel may move to next. A delivered parcel is final; a failed one can be retried. */
    public Set<ParcelStatus> next() {
        return switch (this) {
            case PENDING -> Set.of(COLLECTED, FAILED);
            case COLLECTED -> Set.of(IN_TRANSIT, OUT_FOR_DELIVERY, READY_FOR_PICKUP, FAILED);
            case IN_TRANSIT -> Set.of(ARRIVED, OUT_FOR_DELIVERY, READY_FOR_PICKUP, FAILED);
            case ARRIVED -> Set.of(OUT_FOR_DELIVERY, FAILED);
            case OUT_FOR_DELIVERY -> Set.of(DELIVERED, READY_FOR_PICKUP, FAILED);
            case READY_FOR_PICKUP -> Set.of(DELIVERED, FAILED);
            case FAILED -> Set.of(IN_TRANSIT, OUT_FOR_DELIVERY);
            case DELIVERED -> Set.of();
        };
    }

    public String label() {
        return name().toLowerCase().replace('_', ' ');
    }
}
