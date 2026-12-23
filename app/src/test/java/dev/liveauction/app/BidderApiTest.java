package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class BidderApiTest extends HttpTest {

    @Test
    void adminCreatesABidderWhoCanThenBid() {
        Api.Answer created = api.post("/api/bidders", ADMIN, "{\"name\":\" Dana \"}", Map.of());

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("name").asString()).isEqualTo("Dana");
        String token = created.json().get("token").asString();
        assertThat(api.get("/api/me", token).json().get("admin").asBoolean()).isFalse();
        assertThat(api.bid(openLot(1000, 0), token, 5000).status()).isEqualTo(201);
    }

    @Test
    void onlyTheAdminCreatesBidders() {
        String body = "{\"name\":\"Friend\"}";
        assertThat(api.post("/api/bidders", null, body, Map.of()).status()).isEqualTo(401);
        assertThat(api.post("/api/bidders", newBidder("Normal"), body, Map.of()).status()).isEqualTo(403);
    }

    @Test
    void aNameIsRequired() {
        assertThat(api.post("/api/bidders", ADMIN, "{\"name\":\" \"}", Map.of()).status()).isEqualTo(400);
        assertThat(api.post("/api/bidders", ADMIN, "{\"name\":\"" + "x".repeat(61) + "\"}", Map.of()).status())
                .isEqualTo(400);
    }
}
