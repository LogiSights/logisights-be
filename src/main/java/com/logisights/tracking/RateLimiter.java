package com.logisights.tracking;

import java.util.HashMap;
import java.util.Map;

/** Allows each caller a number of requests per minute. Counts live in memory, so each server has its own. */
class RateLimiter {

    private final int perMinute;
    private final Map<String, Integer> counts = new HashMap<>();
    private long minute;

    RateLimiter(int perMinute) {
        this.perMinute = perMinute;
    }

    synchronized boolean allow(String caller, long epochMillis) {
        long current = epochMillis / 60_000;
        if (current != minute) {
            minute = current;
            counts.clear();
        }
        return counts.merge(caller, 1, Integer::sum) <= perMinute;
    }
}
