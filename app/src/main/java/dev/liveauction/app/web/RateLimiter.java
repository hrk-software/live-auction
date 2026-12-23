package dev.liveauction.app.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * A token bucket for each key. A bucket starts with {@code burst} tokens, every request takes one,
 * and tokens come back at a steady rate. The buckets live in this app instance only, so with two
 * instances a client can get up to twice the rate. That is enough to stop a runaway client.
 */
public class RateLimiter {

    /** {@code allowed} is the answer to the request that created this state. */
    private record Bucket(double tokens, Instant updatedAt, boolean allowed) {
    }

    private final Map<Object, Bucket> buckets = new ConcurrentHashMap<>();
    private final double tokensPerSecond;
    private final int burst;
    private final Clock clock;

    public RateLimiter(double tokensPerSecond, int burst, Clock clock) {
        this.tokensPerSecond = tokensPerSecond;
        this.burst = burst;
        this.clock = clock;
    }

    /** Takes one token, or throws 429 with the number of seconds to wait. */
    public void take(Object key) {
        Instant now = clock.instant();
        // compute() runs one at a time for the same key, so two requests cannot take the same token.
        Bucket bucket = buckets.compute(key, (k, old) -> {
            double tokens = old == null ? burst : tokensAt(old, now);
            return tokens >= 1 ? new Bucket(tokens - 1, now, true) : new Bucket(tokens, now, false);
        });
        if (!bucket.allowed()) {
            long seconds = (long) Math.ceil((1 - bucket.tokens()) / tokensPerSecond);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests.")
                    .withHeader("Retry-After", Long.toString(seconds));
        }
    }

    /** A full bucket is the same as no bucket. Without this the map would grow forever. */
    @Scheduled(fixedDelay = 60_000)
    void forgetFullBuckets() {
        Instant now = clock.instant();
        buckets.values().removeIf(bucket -> tokensAt(bucket, now) >= burst);
    }

    int size() {
        return buckets.size();
    }

    private double tokensAt(Bucket bucket, Instant now) {
        // max: the system clock can jump back a little.
        // Nanoseconds: whole milliseconds would lose time on every call, and a fast caller would never get a token.
        long nanos = Math.max(0, Duration.between(bucket.updatedAt(), now).toNanos());
        return Math.min(burst, bucket.tokens() + nanos / 1_000_000_000.0 * tokensPerSecond);
    }
}
