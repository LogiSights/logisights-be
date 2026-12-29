package com.logisights.driver.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.logisights.parcel.dto.ParcelDto;

/** A parcel on a driver's list, with the other driver when it is about to change hands. */
public record DriverTaskDto(@JsonUnwrapped ParcelDto parcel, Handover handover) {

    /** {@code taking} is true for the driver who should receive the parcel. */
    public record Handover(boolean taking, String name, String phone) {
    }
}
