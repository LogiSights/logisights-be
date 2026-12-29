package com.logisights.driver.entity;

/** The part of a parcel's trip a driver is paid for. */
public enum EarningsLeg {
    /** Between two cities, up to the handover or the pickup point. */
    LONG_TRIP,
    /** Within one city, to the door or the pickup point. */
    DELIVERY
}
