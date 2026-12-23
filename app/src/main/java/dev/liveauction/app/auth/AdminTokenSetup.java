package dev.liveauction.app.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Stores the administrator's token from the environment variable ADMIN_TOKEN when the app starts. */
@Component
class AdminTokenSetup implements ApplicationRunner {

    private static final int MIN_LENGTH = 32;

    private final Bidders bidders;
    private final String token;

    AdminTokenSetup(Bidders bidders, @Value("${ADMIN_TOKEN:}") String token) {
        this.bidders = bidders;
        this.token = token;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (token.isBlank()) {
            return;
        }
        if (token.length() < MIN_LENGTH) {
            throw new IllegalStateException("ADMIN_TOKEN must have at least " + MIN_LENGTH
                    + " characters. Make one with: openssl rand -hex 32");
        }
        bidders.setAdminToken(token);
    }
}
