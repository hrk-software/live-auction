package dev.liveauction.app.demo;

import dev.liveauction.app.web.RateLimiter;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("demo")
class DemoConfig {

    /** For each IP address: 10 new demo bidders at once, then one every 6 minutes. */
    @Bean
    RateLimiter demoSessionRateLimiter(Clock clock) {
        return new RateLimiter(10 / 3600.0, 10, clock);
    }
}
