package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Runs the app with the demo profile in a database schema of its own. */
class DemoTest {

    private static ConfigurableApplicationContext app;
    private static Api api;

    @BeforeAll
    static void start() {
        TestDatabase.prepare();
        app = new SpringApplicationBuilder(LiveAuctionApplication.class).profiles("test", "demo").run(
                "--server.port=0",
                "--spring.flyway.default-schema=" + TestDatabase.DEMO_SCHEMA,
                "--spring.datasource.hikari.schema=" + TestDatabase.DEMO_SCHEMA);
        api = new Api(app.getEnvironment().getRequiredProperty("local.server.port", Integer.class));
        await().atMost(Duration.ofSeconds(10)).until(() -> openLotIds().size() == 12);
    }

    @AfterAll
    static void stop() {
        if (app != null) {
            app.close();
        }
    }

    @Test
    void visitorsGetABidderOfTheirOwnUntilTheLimitForTheirAddress() {
        assertThat(api.get("/api/config").json().get("demo").asBoolean()).isTrue();

        Api.Answer session = api.post("/api/demo/session", null, "", Map.of());
        assertThat(session.status()).isEqualTo(201);
        assertThat(Api.fields(session.json())).containsExactlyInAnyOrder("token", "name");
        String token = session.json().get("token").asString();
        JsonNode me = api.get("/api/me", token).json();
        assertThat(me.get("name")).isEqualTo(session.json().get("name"));
        assertThat(me.get("admin").asBoolean()).isFalse();
        assertThat(api.bid(openLotIds().getLast(), token, 5_000_000).status()).isEqualTo(201);

        for (int i = 2; i <= 10; i++) {
            assertThat(api.post("/api/demo/session", null, "", Map.of()).status()).isEqualTo(201);
        }
        Api.Answer refused = api.post("/api/demo/session", null, "", Map.of());
        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.json().get("code").asString()).isEqualTo("RATE_LIMITED");
        assertThat(refused.header("Retry-After")).isNotNull();
    }

    @Test
    void pricesMoveByThemselvesAndTheLotsAreLabelled() {
        assertThat(openLots().valueStream().map(lot -> lot.get("description").asString()))
                .allMatch(text -> text.startsWith("Simulated listing."));
        int before = bidCount();
        await().atMost(Duration.ofSeconds(20)).until(() -> bidCount() > before);
    }

    @Test
    void aNewRoundStartsWhenAllLotsHaveClosed() {
        List<Long> before = openLotIds();
        app.getBean(JdbcClient.class)
                .sql("UPDATE lot SET starts_at = now() - interval '2 hours', ends_at = now() - interval '1 hour'")
                .update();

        await().atMost(Duration.ofSeconds(20)).until(() -> {
            List<Long> now = openLotIds();
            return now.size() == 12 && now.stream().noneMatch(before::contains);
        });
    }

    private static JsonNode openLots() {
        return api.get("/api/lots?size=100").json().get("items");
    }

    private static List<Long> openLotIds() {
        return openLots().valueStream().map(lot -> lot.get("id").asLong()).toList();
    }

    private static int bidCount() {
        return openLots().valueStream().mapToInt(lot -> lot.get("bidCount").asInt()).sum();
    }
}
