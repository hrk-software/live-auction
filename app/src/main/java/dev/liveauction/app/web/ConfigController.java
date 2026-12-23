package dev.liveauction.app.web;

import java.time.Clock;
import java.time.Instant;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the site needs to know before anything else. */
@RestController
class ConfigController {

    record SiteConfig(boolean demo, Instant serverTime) {
    }

    private final boolean demo;
    private final Clock clock;

    ConfigController(Environment environment, Clock clock) {
        this.demo = environment.acceptsProfiles(Profiles.of("demo"));
        this.clock = clock;
    }

    @GetMapping("/api/config")
    SiteConfig config() {
        return new SiteConfig(demo, clock.instant());
    }
}
