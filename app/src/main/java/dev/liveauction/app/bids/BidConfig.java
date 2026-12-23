package dev.liveauction.app.bids;

import dev.liveauction.app.web.RateLimiter;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class BidConfig {

    /** For each bidder: 10 bids a second, with short bursts of up to 20. */
    @Bean
    RateLimiter bidRateLimiter(Clock clock) {
        return new RateLimiter(10, 20, clock);
    }
}
