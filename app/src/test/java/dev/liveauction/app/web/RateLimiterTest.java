package dev.liveauction.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private final RateLimiter limiter = new RateLimiter(10, 20, clock);

    @Test
    void allowsTheBurstAndThenOneRequestEveryTenthOfASecond() {
        take(20);
        assertRefused("1");

        clock.advance(Duration.ofMillis(100));
        take(1);
        assertRefused("1");

        clock.advance(Duration.ofMinutes(10)); // never more than the burst
        take(20);
        assertRefused("1");
    }

    @Test
    void aVeryFastCallerStillGetsTokensBack() {
        take(20);
        int allowed = 0;
        for (int i = 0; i < 1100; i++) { // 1100 calls in 0.44 seconds
            clock.advance(Duration.ofNanos(400_000));
            try {
                limiter.take("bidder");
                allowed++;
            } catch (ApiException refused) {
                // expected for most of them
            }
        }
        assertThat(allowed).isEqualTo(4);
    }

    @Test
    void saysHowLongToWait() {
        RateLimiter slow = new RateLimiter(10 / 3600.0, 1, clock);
        slow.take("ip");
        assertThatThrownBy(() -> slow.take("ip")).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo("360"));
    }

    @Test
    void oneBidderDoesNotUseUpTheTokensOfAnother() {
        take(20);
        assertThatCode(() -> limiter.take("someone else")).doesNotThrowAnyException();
    }

    @Test
    void forgetsBiddersWhoAreQuiet() {
        limiter.take("a");
        limiter.forgetFullBuckets();
        assertThat(limiter.size()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(1));
        limiter.forgetFullBuckets();
        assertThat(limiter.size()).isZero();
    }

    private void take(int times) {
        for (int i = 0; i < times; i++) {
            limiter.take("bidder");
        }
    }

    private void assertRefused(String retryAfter) {
        assertThatThrownBy(() -> limiter.take("bidder")).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.getStatusCode().value()).isEqualTo(429);
            assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo(retryAfter);
        });
    }
}
