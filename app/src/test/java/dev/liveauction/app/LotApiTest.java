package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class LotApiTest extends HttpTest {

    private static final String[] LOT_FIELDS = {"id", "title", "description", "modelYear", "odometerMiles", "damage",
            "startingPriceCents", "priceCents", "minimumBidCents", "bidCount", "leader", "reserveMet", "startsAt",
            "endsAt", "serverTime", "status", "lastSeq"};

    @Test
    void adminCreatesALotAndEveryoneCanReadIt() {
        String endsAt = Instant.now().plus(Duration.ofDays(1)).toString();
        Api.Answer created = api.post("/api/lots", ADMIN, """
                {"title":" 2020 Corvane Ridge ","modelYear":2020,"odometerMiles":41000,
                 "startingPriceCents":50000,"reservePriceCents":777123,"endsAt":"%s"}
                """.formatted(endsAt), Map.of());

        assertThat(created.status()).isEqualTo(201);
        JsonNode lot = created.json();
        assertThat(created.header("Location")).isEqualTo("/api/lots/" + lot.get("id").asLong());
        assertThat(Api.fields(lot)).containsExactlyInAnyOrder(LOT_FIELDS);
        assertThat(lot.get("title").asString()).isEqualTo("2020 Corvane Ridge");
        assertThat(lot.get("damage").asString()).isEqualTo("None reported");
        assertThat(lot.get("priceCents").isNull()).isTrue();
        assertThat(lot.get("leader").isNull()).isTrue();
        assertThat(lot.get("minimumBidCents").asLong()).isEqualTo(50_000);
        assertThat(lot.get("reserveMet").asBoolean()).isFalse();
        assertThat(lot.get("status").asString()).isEqualTo("OPEN");
        assertThat(lot.get("lastSeq").asLong()).isZero();

        Api.Answer read = api.get("/api/lots/" + lot.get("id").asLong());
        assertThat(read.status()).isEqualTo(200);
        assertThat(Api.fields(read.json())).containsExactlyInAnyOrder(LOT_FIELDS);
    }

    @Test
    void listShowsTheLotThatEndsFirstAtTheTop() {
        Instant now = Instant.now();
        long second = insertLot(1000, 0, now.minusSeconds(60), now.plusSeconds(600));
        long first = insertLot(1000, 0, now.minusSeconds(60), now.plusSeconds(500));

        JsonNode page = api.get("/api/lots?size=100").json();

        assertThat(page.get("total").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(page.get("items").valueStream().map(lot -> lot.get("id").asLong()))
                .containsSubsequence(first, second);
        assertThat(api.get("/api/lots?status=open&page=0&size=1").json().get("items").size()).isEqualTo(1);
        assertThat(api.get("/api/lots?page=5000&size=100").json().get("items").size()).isZero();
    }

    @Test
    void anonymousAndNormalBiddersCannotCreateLots() {
        Api.Answer anonymous = api.post("/api/lots", null, "{}", Map.of());
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.json().get("code").asString()).isEqualTo("UNAUTHORIZED");

        String body = """
                {"title":"Car","modelYear":2020,"odometerMiles":1,"startingPriceCents":100,"endsAt":"%s"}
                """.formatted(Instant.now().plusSeconds(600));
        Api.Answer normal = api.post("/api/lots", newBidder("Normal"), body, Map.of());
        assertThat(normal.status()).isEqualTo(403);
        assertThat(normal.json().get("code").asString()).isEqualTo("FORBIDDEN");
    }

    @Test
    void newLotIsValidated() {
        Api.Answer empty = api.post("/api/lots", ADMIN, "{}", Map.of());
        assertThat(empty.status()).isEqualTo(400);
        assertThat(empty.json().get("code").asString()).isEqualTo("INVALID_REQUEST");
        assertThat(empty.json().get("detail").asString())
                .contains("title", "modelYear", "odometerMiles", "startingPriceCents", "endsAt");

        for (Duration end : new Duration[] {Duration.ofMinutes(-1), Duration.ofDays(91)}) {
            Api.Answer badEnd = api.post("/api/lots", ADMIN, """
                    {"title":"Car","modelYear":2020,"odometerMiles":1,"startingPriceCents":100,"endsAt":"%s"}
                    """.formatted(Instant.now().plus(end)), Map.of());
            assertThat(badEnd.status()).isEqualTo(400);
            assertThat(badEnd.json().get("detail").asString()).contains("endsAt");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/lots?status=sold", "/api/lots?size=0", "/api/lots?size=101", "/api/lots?page=-1",
            "/api/lots/abc"})
    void badParametersAnswer400(String path) {
        Api.Answer answer = api.get(path);
        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.header("Content-Type")).startsWith("application/problem+json");
        assertThat(answer.json().get("code").asString()).isEqualTo("INVALID_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/lots/999999999", "/api/lots/999999999/history", "/api/lots/999999999/stream"})
    void unknownLotAnswers404(String path) {
        Api.Answer answer = api.get(path);
        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.header("Content-Type")).startsWith("application/problem+json");
        assertThat(answer.json().get("code").asString()).isEqualTo("LOT_NOT_FOUND");
    }

    @Test
    void lotSellsWhenItsTimeIsUp() throws Exception {
        String winner = newBidder("Winner");
        Instant now = Instant.now();
        long lot = insertLot(1000, 0, now.minusSeconds(60), now.plusSeconds(3600));
        jdbc.sql("UPDATE lot SET extension_seconds = 0 WHERE id = :id").param("id", lot).update();
        assertThat(api.bid(lot, winner, 5000).status()).isEqualTo(201);
        jdbc.sql("UPDATE lot SET ends_at = now() WHERE id = :id").param("id", lot).update();

        try (EventStream stream = api.stream(lot, 1L)) {
            EventStream.Event closed = stream.next();
            assertThat(closed.id()).isEqualTo(2);
            assertThat(closed.data().get("type").asString()).isEqualTo("CLOSED");
            assertThat(closed.data().get("status").asString()).isEqualTo("SOLD");
        }

        assertThat(api.get("/api/lots/" + lot).json().get("status").asString()).isEqualTo("SOLD");
        assertThat(api.get("/api/lots?status=closed&size=100").json().get("items").valueStream()
                .map(item -> item.get("id").asLong())).contains(lot);
        JsonNode mine = api.get("/api/me/bids", winner).json().get(0);
        assertThat(mine.get("won").asBoolean()).isTrue();
        assertThat(mine.get("yourMaxCents").asLong()).isEqualTo(5000);
    }
}
