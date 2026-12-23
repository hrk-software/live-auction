package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Collects everything the public can see about a lot and looks for things that must stay secret. */
class PrivacyTest extends HttpTest {

    @Test
    void nobodySeesTheMaximumTheNameOrTheIdOfSomeoneElse() throws Exception {
        String leaderToken = newBidder("Secretleader");
        String rivalToken = newBidder("Secretrival");
        long lot = openLot(100_000, 0);

        List<JsonNode> seen = new ArrayList<>();
        try (EventStream stream = api.stream(lot, null)) {
            assertThat(api.bid(lot, leaderToken, 555_321).status()).isEqualTo(201);
            seen.add(api.bid(lot, rivalToken, 400_000).json());
            seen.add(api.bid(lot, rivalToken, 404_999).json()); // too low, the answer is an error
            for (EventStream.Event event : stream.next(2)) {
                assertThat(Api.fields(event.data())).containsExactlyInAnyOrder("seq", "type", "at", "priceCents",
                        "bidder", "bidCount", "endsAt", "status", "minimumBidCents");
                seen.add(event.data());
            }
        }
        seen.add(api.get("/api/lots/" + lot).json());
        seen.add(api.get("/api/lots/" + lot + "/history").json());
        seen.add(api.get("/api/lots?size=100").json().get("items").valueStream()
                .filter(item -> item.get("id").asLong() == lot).findFirst().orElseThrow());

        List<JsonNode> values = seen.stream().flatMap(node -> leaves(node).stream()).toList();
        // The rival's own maximum is secret from everyone else too, so it is not in the public answers.
        assertThat(numbers(values)).contains(405_000L).doesNotContain(555_321L, 400_000L);
        assertThat(texts(values)).contains("Bidder 1").noneMatch(text -> text.contains("Secret"));
        assertThat(seen).noneMatch(node -> node.findValue("leaderId") != null || node.findValue("bidderId") != null);

        // The rival's own page shows the rival's maximum, and still not the leader's.
        List<JsonNode> rivals = leaves(api.get("/api/me/bids", rivalToken).json());
        assertThat(numbers(rivals)).contains(400_000L).doesNotContain(555_321L);
    }

    @Test
    void belowTheReserveNeitherTheReserveNorAMaximumIsShown() throws Exception {
        String leader = newBidder("Careful");
        String rival = newBidder("Curious");
        long lot = openLot(100_000, 777_123);

        List<JsonNode> seen = new ArrayList<>();
        try (EventStream stream = api.stream(lot, null)) {
            seen.add(api.bid(lot, leader, 155_321).json());
            seen.add(api.bid(lot, rival, 120_000).json());
            stream.next(2).forEach(event -> seen.add(event.data()));
        }
        JsonNode state = api.get("/api/lots/" + lot).json();
        assertThat(state.get("reserveMet").asBoolean()).isFalse();
        seen.add(state);
        seen.add(api.get("/api/lots/" + lot + "/history").json());

        List<Long> numbers = numbers(seen.stream().flatMap(node -> leaves(node).stream()).toList());
        // The starting price, and then one step above the rival. Both would be the same without a reserve.
        assertThat(numbers).contains(100_000L, 125_000L).doesNotContain(155_321L, 120_000L, 777_123L);
        assertThat(numbers(leaves(api.get("/api/me/bids", rival).json())))
                .contains(120_000L).doesNotContain(155_321L, 777_123L);
    }

    /** This is a rule of the auction, not a leak: the system bids up to the reserve for a leader who can pay it. */
    @Test
    void onceMetTheReserveBecomesThePriceAndTheMaximumStaysSecret() {
        long lot = openLot(100_000, 777_123);
        api.bid(lot, newBidder("Generous"), 900_321);

        JsonNode state = api.get("/api/lots/" + lot).json();

        assertThat(state.get("reserveMet").asBoolean()).isTrue();
        assertThat(state.get("priceCents").asLong()).isEqualTo(777_123);
        assertThat(numbers(leaves(state))).doesNotContain(900_321L);
    }

    private static List<JsonNode> leaves(JsonNode node) {
        if (!node.isContainer()) {
            return List.of(node);
        }
        return node.valueStream().flatMap(child -> leaves(child).stream()).toList();
    }

    private static List<Long> numbers(List<JsonNode> values) {
        return values.stream().filter(JsonNode::isNumber).map(JsonNode::asLong).toList();
    }

    private static List<String> texts(List<JsonNode> values) {
        return values.stream().filter(JsonNode::isString).map(JsonNode::asString).toList();
    }
}
