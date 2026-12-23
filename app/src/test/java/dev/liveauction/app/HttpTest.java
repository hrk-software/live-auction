package dev.liveauction.app;

import dev.liveauction.app.auth.Bidders;
import dev.liveauction.app.auth.Tokens;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Starts the whole app on a free port. All subclasses share one running app and one database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class HttpTest {

    protected static final String ADMIN = "test-admin-token-0123456789-0123456789";

    static {
        TestDatabase.prepare();
    }

    @LocalServerPort
    private int port;

    @Autowired
    protected Bidders bidders;

    @Autowired
    protected JdbcClient jdbc;

    protected Api api;

    @BeforeEach
    void connect() {
        api = new Api(port);
    }

    /** Creates a bidder and returns the token. */
    protected String newBidder(String name) {
        String token = Tokens.random();
        bidders.create(name, token);
        return token;
    }

    protected long openLot(long startingCents, long reserveCents) {
        Instant now = Instant.now();
        return insertLot(startingCents, reserveCents, now.minusSeconds(60), now.plus(Duration.ofHours(1)));
    }

    /** Straight into the table, because the API does not allow a lot that has already ended. */
    protected long insertLot(long startingCents, long reserveCents, Instant startsAt, Instant endsAt) {
        return jdbc.sql("""
                        INSERT INTO lot (title, model_year, odometer_miles, starting_price_cents, reserve_price_cents,
                                         starts_at, ends_at)
                        VALUES ('Test car', 2020, 1000, :starting, :reserve, :startsAt, :endsAt)
                        RETURNING id
                        """)
                .param("starting", startingCents)
                .param("reserve", reserveCents)
                .param("startsAt", startsAt.atOffset(ZoneOffset.UTC))
                .param("endsAt", endsAt.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }
}
