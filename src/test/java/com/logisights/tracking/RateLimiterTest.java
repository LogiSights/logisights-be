package com.logisights.tracking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    @Test
    void countsEachCallerSeparatelyAndStartsAgainEveryMinute() {
        RateLimiter limiter = new RateLimiter(2);
        assertThat(limiter.allow("a", 0)).isTrue();
        assertThat(limiter.allow("a", 1_000)).isTrue();
        assertThat(limiter.allow("a", 59_999)).isFalse();
        assertThat(limiter.allow("b", 59_999)).isTrue();
        assertThat(limiter.allow("a", 60_000)).isTrue();
    }
}
