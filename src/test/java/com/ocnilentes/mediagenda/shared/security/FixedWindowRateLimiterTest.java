package com.ocnilentes.mediagenda.shared.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class FixedWindowRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-02T15:00:00Z"));
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(2, Duration.ofMinutes(1), clock);

    @Test
    void allowsUpToTheLimitThenAsksToWait() {
        assertEquals(0, limiter.tryAcquire("1.1.1.1"));
        assertEquals(0, limiter.tryAcquire("1.1.1.1"));

        clock.advance(Duration.ofSeconds(20));
        long retryAfter = limiter.tryAcquire("1.1.1.1");

        assertEquals(40, retryAfter);
    }

    @Test
    void countsEachClientSeparately() {
        limiter.tryAcquire("1.1.1.1");
        limiter.tryAcquire("1.1.1.1");

        assertTrue(limiter.tryAcquire("1.1.1.1") > 0);
        assertEquals(0, limiter.tryAcquire("2.2.2.2"));
    }

    @Test
    void resetsWhenTheWindowEnds() {
        limiter.tryAcquire("1.1.1.1");
        limiter.tryAcquire("1.1.1.1");

        clock.advance(Duration.ofMinutes(1));

        assertEquals(0, limiter.tryAcquire("1.1.1.1"));
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
