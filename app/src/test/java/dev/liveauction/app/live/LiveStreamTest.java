package dev.liveauction.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.liveauction.app.EventStream;
import dev.liveauction.app.HttpTest;
import java.time.Duration;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LiveStreamTest extends HttpTest {

    @Autowired
    private StreamHub hub;

    @Test
    void aNewClientGetsTheLatestEventAndThenLiveOnes() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        raise(lot, anna, 1, 3);

        try (EventStream stream = api.stream(lot, null)) {
            assertThat(stream.response().statusCode()).isEqualTo(200);
            assertThat(stream.response().headers().firstValue("Content-Type").orElseThrow())
                    .startsWith("text/event-stream");
            EventStream.Event latest = stream.next();
            assertThat(latest.id()).isEqualTo(3);
            assertThat(latest.name()).isEqualTo("lot");
            assertThat(latest.data().get("bidder").asString()).isEqualTo("Bidder 1");
            assertThat(latest.data().get("minimumBidCents").asLong()).isEqualTo(1500);

            raise(lot, anna, 4, 4);
            assertThat(stream.next().id()).isEqualTo(4);
        }
    }

    @Test
    void aClientThatComesBackGetsWhatItMissedExactlyOnce() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        raise(lot, anna, 1, 5);

        try (EventStream stream = api.stream(lot, 2L)) {
            assertThat(ids(stream.next(3))).containsExactly(3L, 4L, 5L);
            raise(lot, anna, 6, 7);
            assertThat(ids(stream.next(2))).containsExactly(6L, 7L);
            assertThat(stream.isQuiet()).isTrue();
        }
    }

    @Test
    void openingAStreamDuringABiddingWarLosesNothing() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        raise(lot, anna, 1, 1);

        // 18 more bids stay below the rate limit of one bidder.
        Thread bidding = Thread.ofVirtual().start(() -> raise(lot, anna, 2, 19));
        try (EventStream first = api.stream(lot, 0L);
             EventStream second = api.stream(lot, 0L);
             EventStream third = api.stream(lot, 0L)) {
            List<Long> all = LongStream.rangeClosed(1, 19).boxed().toList();
            assertThat(ids(first.next(19))).isEqualTo(all);
            assertThat(ids(second.next(19))).isEqualTo(all);
            assertThat(ids(third.next(19))).isEqualTo(all);
        }
        bidding.join();
    }

    @Test
    void anUnusableLastEventIdDoesNotSilenceTheStream() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        raise(lot, anna, 1, 1);

        try (EventStream stream = api.stream(lot, 999L)) {
            raise(lot, anna, 2, 2);
            assertThat(stream.next().id()).isEqualTo(2);
        }
        try (EventStream stream = api.stream(lot, -5L)) {
            assertThat(ids(stream.next(2))).containsExactly(1L, 2L);
        }
    }

    @Test
    void theListenerReconnectsAndCatchesUp() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        try (EventStream stream = api.stream(lot, null)) {
            raise(lot, anna, 1, 1);
            assertThat(stream.next().id()).isEqualTo(1);

            int killed = jdbc.sql("""
                            SELECT pg_terminate_backend(pid) FROM pg_stat_activity
                            WHERE application_name = 'live-auction-listener' AND datname = current_database()
                            """)
                    .query(Boolean.class).list().size();
            assertThat(killed).isPositive();

            raise(lot, anna, 2, 3); // nobody is listening right now
            assertThat(ids(stream.next(2))).containsExactly(2L, 3L);
        }
    }

    @Test
    void aClosedConnectionIsForgotten() throws Exception {
        String anna = newBidder("Anna");
        long lot = openLot(1000, 0);
        EventStream stream = api.stream(lot, null);
        await().until(() -> hub.watching(lot) == 1);
        stream.close();

        // The server finds out when it writes, which a new bid makes it do.
        long[] max = {2000};
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300)).until(() -> {
            api.bid(lot, anna, max[0]++);
            return hub.watching(lot) == 0;
        });
    }

    @Test
    void aHeadRequestDoesNotOpenAStream() {
        long lot = openLot(1000, 0);
        assertThat(api.head("/api/lots/" + lot + "/stream").status()).isEqualTo(405);
        assertThat(hub.watching(lot)).isZero();
    }

    /** Places the bids with the numbers {@code from} to {@code to}: each raises the bidder's own maximum. */
    private void raise(long lot, String token, int from, int to) {
        for (int i = from; i <= to; i++) {
            assertThat(api.bid(lot, token, 1000 + i).status()).isEqualTo(201);
        }
    }

    private static List<Long> ids(List<EventStream.Event> events) {
        return events.stream().map(EventStream.Event::id).toList();
    }
}
