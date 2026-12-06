package com.ocnilentes.mediagenda.shared.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window rate limiter keyed by client. Enough for a single instance;
 * with several instances each one keeps its own counters.
 */
public class FixedWindowRateLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int maxRequests;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(int maxRequests, Duration window, Clock clock) {
        this.maxRequests = maxRequests;
        this.window = window;
        this.clock = clock;
    }

    /**
     * Counts one request for the key. Returns zero when allowed, otherwise the seconds to wait.
     */
    public long tryAcquire(String key) {
        Instant now = clock.instant();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(existing -> !existing.start().plus(window).isAfter(now));
        }
        Window updated = windows.compute(key, (ignored, current) -> {
            if (current == null || !current.start().plus(window).isAfter(now)) {
                return new Window(now, 1);
            }
            return new Window(current.start(), current.count() + 1);
        });
        if (updated.count() <= maxRequests) {
            return 0;
        }
        long seconds = Duration.between(now, updated.start().plus(window)).toSeconds();
        return Math.max(1, seconds);
    }

    private record Window(Instant start, int count) {
    }
}
