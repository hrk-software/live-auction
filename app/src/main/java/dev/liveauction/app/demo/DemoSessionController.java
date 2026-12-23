package dev.liveauction.app.demo;

import dev.liveauction.app.auth.Bidders;
import dev.liveauction.app.auth.Tokens;
import dev.liveauction.app.web.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gives a visitor a bidder of their own without signing up. */
@RestController
@Profile("demo")
class DemoSessionController {

    record DemoSession(String token, String name) {
    }

    private final Bidders bidders;
    private final RateLimiter rateLimiter;

    DemoSessionController(Bidders bidders, @Qualifier("demoSessionRateLimiter") RateLimiter rateLimiter) {
        this.bidders = bidders;
        this.rateLimiter = rateLimiter;
    }

    /**
     * Behind a proxy every visitor seems to have the proxy's address. Then set
     * SERVER_FORWARD_HEADERS_STRATEGY=native so that the server reads the real one.
     */
    @PostMapping("/api/demo/session")
    @ResponseStatus(HttpStatus.CREATED)
    DemoSession create(HttpServletRequest request) {
        rateLimiter.take(request.getRemoteAddr());
        String token = Tokens.random();
        String name = "Demo bidder " + ThreadLocalRandom.current().nextInt(1000, 10_000);
        bidders.create(name, token);
        return new DemoSession(token, name);
    }
}
