package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import dev.liveauction.engine.LotAudit;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

class BidApiTest extends HttpTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void theSystemBidsUpToTheMaximumOfTheLeader() {
        String anna = newBidder("Anna");
        String ben = newBidder("Ben");
        long lot = openLot(10_000, 0);

        Api.Answer first = api.bid(lot, anna, 50_000);
        assertThat(first.status()).isEqualTo(201);
        assertThat(Api.fields(first.json()))
                .containsExactlyInAnyOrder("seq", "priceCents", "leading", "endsAt", "replayed");
        assertThat(first.json().get("priceCents").asLong()).isEqualTo(10_000);
        assertThat(first.json().get("leading").asBoolean()).isTrue();

        Api.Answer second = api.bid(lot, ben, 30_000);
        assertThat(second.status()).isEqualTo(201);
        assertThat(second.json().get("leading").asBoolean()).isFalse();
        assertThat(second.json().get("priceCents").asLong()).isEqualTo(31_000);

        JsonNode state = api.get("/api/lots/" + lot).json();
        assertThat(state.get("leader").asString()).isEqualTo("Bidder 1");
        assertThat(state.get("bidCount").asInt()).isEqualTo(2);
        assertThat(state.get("minimumBidCents").asLong()).isEqualTo(32_000);

        JsonNode bens = api.get("/api/me/bids", ben).json().get(0);
        assertThat(Api.fields(bens)).containsExactlyInAnyOrder("lot", "yourMaxCents", "leading", "won");
        assertThat(bens.get("yourMaxCents").asLong()).isEqualTo(30_000);
        assertThat(bens.get("leading").asBoolean()).isFalse();
        assertThat(bens.get("won").asBoolean()).isFalse();
    }

    @Test
    void aBidderCanAskAboutOneLot() {
        String anna = newBidder("Anna");
        long lot = openLot(10_000, 0);
        String path = "/api/lots/" + lot + "/my-bid";

        assertProblem(api.get(path), 401, "UNAUTHORIZED");
        assertProblem(api.get(path, anna), 404, "NO_BID");

        api.bid(lot, anna, 50_000);
        JsonNode mine = api.get(path, anna).json();
        assertThat(Api.fields(mine)).containsExactlyInAnyOrder("lot", "yourMaxCents", "leading", "won");
        assertThat(mine.get("lot").get("id").asLong()).isEqualTo(lot);
        assertThat(mine.get("yourMaxCents").asLong()).isEqualTo(50_000);
        assertThat(mine.get("leading").asBoolean()).isTrue();
        assertProblem(api.get(path, newBidder("Ben")), 404, "NO_BID");
    }

    @Test
    void historyIsNewestFirstAndHasAtMostFiftyEntries() {
        String bidder = newBidder("Raiser");
        long lot = openLot(1000, 0);
        for (int i = 0; i < 53; i++) {
            Api.Answer answer = api.bid(lot, bidder, 1000 + i);
            while (answer.status() == 429) {
                pause(150);
                answer = api.bid(lot, bidder, 1000 + i);
            }
            assertThat(answer.status()).isEqualTo(201);
        }

        JsonNode history = api.get("/api/lots/" + lot + "/history").json();

        assertThat(history.size()).isEqualTo(50);
        assertThat(history.get(0).get("seq").asLong()).isEqualTo(53);
        assertThat(history.get(49).get("seq").asLong()).isEqualTo(4);
        assertThat(Api.fields(history.get(0)))
                .containsExactlyInAnyOrder("seq", "type", "at", "priceCents", "bidder", "endsAt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Bearer ", "Bearer wrong-token", "Basic dGVzdDp0ZXN0"})
    void withoutAValidTokenTheAnswerIs401(String authorization) {
        Map<String, String> headers = authorization.isEmpty() ? Map.of() : Map.of("Authorization", authorization);
        Api.Answer answer = api.post("/api/lots/1/bids", null, "{\"maxCents\":1}", headers);
        assertProblem(answer, 401, "UNAUTHORIZED");
        assertThat(answer.header("WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(api.get("/api/me").status()).isEqualTo(401);
        assertThat(api.get("/api/me/bids").status()).isEqualTo(401);
    }

    @Test
    void meShowsWhoTheTokenBelongsTo() {
        JsonNode me = api.get("/api/me", newBidder("Clara")).json();
        assertThat(Api.fields(me)).containsExactlyInAnyOrder("id", "name", "admin");
        assertThat(me.get("name").asString()).isEqualTo("Clara");
        assertThat(me.get("admin").asBoolean()).isFalse();
        assertThat(api.get("/api/me", ADMIN).json().get("admin").asBoolean()).isTrue();
    }

    @Test
    void aBidMustReachTheMinimum() {
        String anna = newBidder("Anna");
        String ben = newBidder("Ben");
        long lot = openLot(10_000, 0);

        Api.Answer belowStart = api.bid(lot, anna, 9_999);
        assertProblem(belowStart, 422, "TOO_LOW");
        assertThat(belowStart.json().get("minimumCents").asLong()).isEqualTo(10_000);

        assertThat(api.bid(lot, anna, 20_000).status()).isEqualTo(201);
        assertThat(api.bid(lot, ben, 10_999).json().get("minimumCents").asLong()).isEqualTo(11_000);
        // The leader learns only their own maximum plus one.
        assertThat(api.bid(lot, anna, 20_000).json().get("minimumCents").asLong()).isEqualTo(20_001);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, 10_000_000_001L})
    void impossibleAmountsAreRefused(long maxCents) {
        assertProblem(api.bid(openLot(1000, 0), newBidder("Anna"), maxCents), 422, "INVALID_AMOUNT");
    }

    @Test
    void bidsOutsideTheAuctionTimeAreRefused() {
        String anna = newBidder("Anna");
        Instant now = Instant.now();
        long later = insertLot(1000, 0, now.plusSeconds(600), now.plusSeconds(1200));
        long ended = insertLot(1000, 0, now.minusSeconds(1200), now.minusSeconds(600));

        assertProblem(api.bid(later, anna, 5000), 409, "NOT_STARTED");
        assertProblem(api.bid(ended, anna, 5000), 409, "CLOSED");
        assertProblem(api.bid(999_999_999, anna, 5000), 404, "LOT_NOT_FOUND");
    }

    @Test
    void sendingTheSameRequestAgainCountsOnce() {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        UUID key = UUID.randomUUID();

        Api.Answer first = api.bid(lot, anna, 5000, key);
        Api.Answer again = api.bid(lot, anna, 5000, key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(first.json().get("replayed").asBoolean()).isFalse();
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.json().get("replayed").asBoolean()).isTrue();
        assertThat(again.json().get("seq")).isEqualTo(first.json().get("seq"));
        assertThat(again.json().get("endsAt")).isEqualTo(first.json().get("endsAt"));
        assertThat(api.get("/api/lots/" + lot).json().get("bidCount").asInt()).isEqualTo(1);

        assertProblem(api.bid(lot, anna, 6000, key), 409, "REQUEST_ID_REUSED");
        assertProblem(api.bid(openLot(1000, 0), anna, 5000, key), 409, "REQUEST_ID_REUSED");
    }

    @Test
    void badRequestsAnswer400() {
        String anna = newBidder("Anna");
        String path = "/api/lots/" + openLot(1000, 0) + "/bids";
        Map<String, String> key = Map.of("Idempotency-Key", UUID.randomUUID().toString());

        assertProblem(api.post(path, anna, "{\"maxCents\":5000}", Map.of()), 400, "INVALID_REQUEST");
        assertProblem(api.post(path, anna, "{\"maxCents\":5000}", Map.of("Idempotency-Key", "x")), 400,
                "INVALID_REQUEST");
        for (String body : new String[] {"", "{", "{}", "{\"maxCents\":null}", "{\"maxCents\":5000.5}",
                "{\"maxCents\":\"many\"}", "{\"maxCents\":99999999999999999999}"}) {
            assertProblem(api.post(path, anna, body, key), 400, "INVALID_REQUEST");
        }
    }

    @Test
    void aBidderWhoSendsTooMuchIsSlowedDown() throws Exception {
        String busy = newBidder("Busy");
        long lot = openLot(1000, 0);

        List<Api.Answer> answers = inParallel(60, i -> api.bid(lot, busy, 1));

        List<Api.Answer> refused = answers.stream().filter(answer -> answer.status() == 429).toList();
        assertThat(refused).isNotEmpty();
        assertProblem(refused.get(0), 429, "RATE_LIMITED");
        assertThat(Integer.parseInt(refused.get(0).header("Retry-After"))).isGreaterThanOrEqualTo(1);
        // Someone else is not affected.
        assertThat(api.bid(lot, newBidder("Calm"), 5000).status()).isEqualTo(201);
    }

    @Test
    void manyBiddersAtOnceLeaveACorrectLot() throws Exception {
        long lot = openLot(1000, 200_000);
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            tokens.add(newBidder("Crowd " + i));
        }

        List<Api.Answer> answers = inParallel(200, i ->
                api.bid(lot, tokens.get(i % 20), 1000 + (i * 7919L) % 400_000));

        long accepted = answers.stream().filter(answer -> answer.status() == 201).count();
        assertThat(answers).allMatch(answer -> answer.status() == 201 || answer.status() == 422);
        assertThat(api.get("/api/lots/" + lot).json().get("bidCount").asLong()).isEqualTo(accepted);
        assertThat(new LotAudit(dataSource).check(lot)).isEmpty();
    }

    @Test
    void theSameRequestSentAtTheSameTimeCountsOnce() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        UUID key = UUID.randomUUID();

        List<Api.Answer> answers = inParallel(10, i -> api.bid(lot, anna, 5000, key));

        assertThat(answers.stream().filter(answer -> answer.status() == 201)).hasSize(1);
        assertThat(answers.stream().filter(answer -> answer.status() == 200)).hasSize(9);
        assertThat(api.get("/api/lots/" + lot).json().get("bidCount").asInt()).isEqualTo(1);
    }

    private interface Call {
        Api.Answer run(int number);
    }

    private static List<Api.Answer> inParallel(int count, Call call) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(20)) {
            List<Future<Api.Answer>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int number = i;
                futures.add(threads.submit(() -> call.run(number)));
            }
            List<Api.Answer> answers = new ArrayList<>();
            for (Future<Api.Answer> future : futures) {
                answers.add(future.get());
            }
            return answers;
        }
    }

    private static void assertProblem(Api.Answer answer, int status, String code) {
        assertThat(answer.status()).as(answer.text()).isEqualTo(status);
        assertThat(answer.header("Content-Type")).startsWith("application/problem+json");
        assertThat(answer.json().get("status").asInt()).isEqualTo(status);
        assertThat(answer.json().get("code").asString()).isEqualTo(code);
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
