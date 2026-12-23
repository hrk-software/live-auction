package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** A second app on the same database. Starting it also shows that a restart leaves the schema alone. */
class TwoAppsTest extends HttpTest {

    @Test
    void bothAppsDeliverEveryBidNoMatterWhichOneTookIt() throws Exception {
        String anna = newBidder("Anna");
        String ben = newBidder("Ben");
        long lot = openLot(1000, 0);

        try (ConfigurableApplicationContext second = new SpringApplicationBuilder(LiveAuctionApplication.class)
                .profiles("test").run("--server.port=0")) {
            Api otherApi = new Api(second.getEnvironment().getRequiredProperty("local.server.port", Integer.class));

            try (EventStream here = api.stream(lot, null); EventStream there = otherApi.stream(lot, null)) {
                assertThat(api.bid(lot, anna, 10_000).status()).isEqualTo(201);
                assertThat(otherApi.bid(lot, ben, 20_000).status()).isEqualTo(201);
                assertThat(api.bid(lot, anna, 30_000).status()).isEqualTo(201);

                assertThat(here.next(3)).extracting(EventStream.Event::id).containsExactly(1L, 2L, 3L);
                assertThat(there.next(3)).extracting(EventStream.Event::id).containsExactly(1L, 2L, 3L);
                assertThat(here.isQuiet()).isTrue();
                assertThat(there.isQuiet()).isTrue();
            }
        }
    }
}
