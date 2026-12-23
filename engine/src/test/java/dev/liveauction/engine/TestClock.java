package dev.liveauction.engine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/** A clock that moves only when told to, or by a fixed step on every reading. */
final class TestClock extends Clock {

    private final AtomicReference<Instant> now;
    private final Duration step;

    private TestClock(Instant start, Duration step) {
        this.now = new AtomicReference<>(start);
        this.step = step;
    }

    static TestClock stoppedAt(Instant start) {
        return new TestClock(start, Duration.ZERO);
    }

    /** Every reading is later than the one before, so a race over the end is short and always happens. */
    static TestClock ticking(Instant start, Duration step) {
        return new TestClock(start, step);
    }

    void set(Instant time) {
        now.set(time);
    }

    void advance(Duration duration) {
        now.updateAndGet(time -> time.plus(duration));
    }

    @Override
    public Instant instant() {
        return now.getAndUpdate(time -> time.plus(step));
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException();
    }
}
