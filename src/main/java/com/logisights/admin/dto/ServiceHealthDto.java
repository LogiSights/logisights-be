package com.logisights.admin.dto;

/** One line of the admin health panel. A service that is switched off is reported as such, not as healthy. */
public record ServiceHealthDto(String name, Status status, String detail) {

    public enum Status {
        OPERATIONAL, DEGRADED, DOWN, NOT_CONFIGURED
    }
}
