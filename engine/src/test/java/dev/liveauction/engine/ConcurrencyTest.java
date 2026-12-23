package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.liveauction.engine.BidResult.Accepted;
import dev.liveauction.engine.BidResult.Rejected;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class ConcurrencyTest extends DatabaseTest {

    private TestClock clock;
    private BiddingEngine engine;

    @BeforeEach
    void openAuction() {
        clock = TestClock.stoppedAt(START);
        engine = new BiddingEngine(database.dataSource(), clock);
    }

    /**
     * The maximums are far apart, so the two highest always count and the result is known in advance,
     * whatever the order: the highest wins and pays one step above the second highest.
     */
    @RepeatedTest(5)
    void sixtyFourBiddersOnOneLot() throws Exception {
        int bidders = 64;
        long lot = database.newLot(1_000_00, 0, START, END, 30);
        List<Long> ids = database.newBidders(bidders);

        Together.run(bidders, i -> () -> engine.place(bid(lot, ids.get(i), 1_000_00 + i * 1_000_00L)));

        long second = 1_000_00 + 62 * 1_000_00L;
        assertThat(database.number("SELECT leader_id FROM lot WHERE id = " + lot)).isEqualTo(ids.get(63));
        assertThat(database.number("SELECT price_cents FROM lot WHERE id = " + lot)).isEqualTo(second + 250_00);
        assertCorrect(lot);
    }

    @Test
    void sixtyFourBiddersKeepBiddingOnOneLot() throws Exception {
        int bidders = 64;
        long lot = database.newLot(100_00, 5_000_00, START, END, 30);
        List<Long> ids = database.newBidders(bidders);

        List<Integer> acceptedByThread = Together.run(bidders, i -> () -> {
            Random random = new Random(i);
            int accepted = 0;
            long next = 100_00;
            for (int n = 0; n < 25; n++) {
                BidResult result = engine.place(bid(lot, ids.get(i), next));
                if (result instanceof Accepted) {
                    accepted++;
                }
                // Mostly bid the lowest amount that is allowed, which causes many ties and near misses.
                long minimum = result instanceof Rejected rejected ? rejected.minimumCents() : next + 5_00;
                next = minimum + random.nextInt(3) * 5_00;
            }
            return accepted;
        });

        int accepted = acceptedByThread.stream().mapToInt(Integer::intValue).sum();
        assertThat(accepted).isGreaterThan(64);
        assertThat(database.number("SELECT count(*) FROM bid WHERE lot_id = " + lot)).isEqualTo(accepted);
        assertCorrect(lot);
    }

    @Test
    void manyLotsInParallel() throws Exception {
        List<Long> lots = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            lots.add(database.newLot(100_00, i * 50_00, START, END, 30));
        }
        List<Long> ids = database.newBidders(16);

        Together.run(16, i -> () -> {
            Random random = new Random(i);
            for (int n = 0; n < 200; n++) {
                long lot = lots.get(random.nextInt(lots.size()));
                engine.place(bid(lot, ids.get(i), 100_00 + random.nextInt(2_000) * 5_00L));
            }
            return null;
        });

        lots.forEach(this::assertCorrect);
    }

    @RepeatedTest(50)
    void identicalRequestsAtTheSameMomentCountOnce() throws Exception {
        long lot = database.newLot(100_00, 0, START, END, 30);
        PlaceBid request = bid(lot, database.newBidder(), 300_00);

        List<BidResult> results = Together.run(4, i -> () -> engine.place(request));

        assertThat(results).containsOnly(new Accepted(lot, 1, 100_00, true, END, false),
                new Accepted(lot, 1, 100_00, true, END, true));
        assertThat(results).filteredOn(result -> !accepted(result).replayed()).hasSize(1);
        assertCorrect(lot);
    }

    @RepeatedTest(50)
    void oneRequestIdOnTwoLotsCountsOnOne() throws Exception {
        long bidder = database.newBidder();
        UUID id = UUID.randomUUID();
        List<Long> lots = List.of(database.newLot(100_00, 0, START, END, 30),
                database.newLot(100_00, 0, START, END, 30));

        List<BidResult> results = Together.run(2, i -> () ->
                engine.place(new PlaceBid(lots.get(i), bidder, 300_00, id)));

        assertThat(results).filteredOn(Accepted.class::isInstance).hasSize(1);
        assertThat(results).contains(new Rejected(Reason.REQUEST_ID_REUSED, null));
        lots.forEach(this::assertCorrect);
    }

    /** The bid arrives in time but gets the lock too late. Reading the clock too early would accept it. */
    @Test
    void bidThatWaitsForTheLockUntilTheEndIsRefused() throws Exception {
        long lot = database.newLot(100_00, 0, START, END, 30);
        long bidder = database.newBidder();
        clock.set(END.minusSeconds(1));

        try (Connection other = database.dataSource().getConnection(); Statement lock = other.createStatement()) {
            other.setAutoCommit(false);
            lock.execute("SELECT 1 FROM lot WHERE id = " + lot + " FOR UPDATE");
            int lockOwner = other.unwrap(org.postgresql.PGConnection.class).getBackendPID();

            CompletableFuture<BidResult> waiting =
                    CompletableFuture.supplyAsync(() -> engine.place(bid(lot, bidder, 300_00)));
            waitUntilSomeoneIsBlockedBy(lockOwner);
            clock.set(END);
            other.rollback();

            assertRejected(waiting.get(30, TimeUnit.SECONDS), Reason.CLOSED);
        }
    }

    /** Each reading of the clock is 1 ms later, so bidders and closers meet right at the end. */
    @RepeatedTest(30)
    void biddersRaceAgainstClosing() throws Exception {
        raceToTheEnd(0);
    }

    /** With an extension, bids also keep moving the end away from the closers. */
    @RepeatedTest(10)
    void biddersRaceAgainstClosingWithSoftClose() throws Exception {
        raceToTheEnd(1);
    }

    private void raceToTheEnd(int extensionSeconds) throws Exception {
        Duration step = extensionSeconds == 0 ? Duration.ofMillis(1) : Duration.ofMillis(200);
        Instant end = START.plus(step.multipliedBy(40));
        BiddingEngine racing = new BiddingEngine(database.dataSource(), TestClock.ticking(START, step));
        long lot = database.newLot(100_00, 0, START, end, extensionSeconds);
        List<Long> ids = database.newBidders(6);
        String isOpen = "SELECT count(*) FROM lot WHERE status = 'OPEN' AND id = " + lot;

        List<Integer> closedByThread = Together.run(8, i -> () -> {
            int closed = 0;
            // The limit only matters when the engine is broken: then the test fails instead of running forever.
            for (int n = 1; n <= 5_000 && database.number(isOpen) == 1; n++) {
                if (i < 6) {
                    // At most 60 bids each, so a lot that every bid extends still ends.
                    if (n <= 60) {
                        racing.place(bid(lot, ids.get(i), 100_00 + n * 20_00L + i * 5_00L));
                    }
                } else {
                    closed += racing.closeDue(10);
                }
            }
            return closed;
        });

        assertThat(closedByThread.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
        assertCorrect(lot);
    }

    private void waitUntilSomeoneIsBlockedBy(int backend) throws Exception {
        String blocked = "SELECT count(*) FROM pg_stat_activity WHERE " + backend + " = ANY(pg_blocking_pids(pid))";
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (database.number(blocked) == 0) {
            assertThat(System.nanoTime()).as("the bid should wait for the lock").isLessThan(deadline);
            Thread.sleep(5);
        }
    }
}
