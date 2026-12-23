package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.liveauction.engine.BidResult.Accepted;
import dev.liveauction.engine.BidResult.Rejected;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Thousands of random auctions. After each one the audit replays it with its own price logic. */
class RandomAuctionTest extends DatabaseTest {

    private static final int AUCTIONS = 3_000;
    /** Prices around every increment boundary, where mistakes are most likely. */
    private static final long[] BOUNDARIES = {100_00, 500_00, 1_000_00, 5_000_00, 10_000_00};

    private TestClock clock;
    private BiddingEngine engine;

    @Test
    void everyRandomAuctionPassesTheAudit() {
        List<Long> bidders = database.newBidders(4);
        int bids = 0;
        for (int seed = 0; seed < AUCTIONS; seed++) {
            bids += playAuction(seed, bidders);
        }
        assertThat(bids).as("accepted bids in all auctions").isGreaterThan(3 * AUCTIONS);
    }

    /** The seed is in every message, so a failure can be repeated. */
    private int playAuction(int seed, List<Long> bidders) {
        Random random = new Random(seed);
        clock = TestClock.stoppedAt(START);
        engine = new BiddingEngine(database.dataSource(), clock);
        long middle = BOUNDARIES[random.nextInt(BOUNDARIES.length)];
        long reserve = random.nextBoolean() ? 0 : near(middle, random);
        long lot = database.newLot(near(middle, random) / 2 + 1, reserve, START, END, random.nextInt(3) * 60);

        List<PlaceBid> accepted = new ArrayList<>();
        int requests = 3 + random.nextInt(8);
        for (int i = 0; i < requests; i++) {
            clock.advance(Duration.ofSeconds(random.nextInt(900)));
            PlaceBid request = !accepted.isEmpty() && random.nextInt(10) == 0
                    ? accepted.get(random.nextInt(accepted.size()))
                    : bid(lot, bidders.get(random.nextInt(bidders.size())), near(middle, random));
            BidResult result = engine.place(request);

            if (result instanceof Accepted answer) {
                assertThat(answer.replayed()).as("replayed, seed %d", seed).isEqualTo(accepted.contains(request));
                if (!answer.replayed()) {
                    accepted.add(request);
                }
            } else if (((Rejected) result).reason() == Reason.TOO_LOW) {
                accepted.add(bidExactlyTheMinimum(request, ((Rejected) result).minimumCents(), seed));
            }
        }
        clock.set(END.plusSeconds(3_600));
        assertThat(engine.closeDue(10)).as("closed lots, seed %d", seed).isEqualTo(1);
        assertThat(audit.check(lot)).as("broken truths, seed %d", seed).isEmpty();
        assertThat(count(lot)).as("bids stored, seed %d", seed).isEqualTo(accepted.size());
        return accepted.size();
    }

    /** The audit sees only accepted bids. This checks the refused ones: the minimum must be exact. */
    private PlaceBid bidExactlyTheMinimum(PlaceBid refused, long minimum, int seed) {
        assertThat(refused.maxCents()).as("refused bid, seed %d", seed).isLessThan(minimum);
        assertTooLow(engine.place(bid(refused.lotId(), refused.bidderId(), minimum - 1)), minimum);
        PlaceBid lowest = bid(refused.lotId(), refused.bidderId(), minimum);
        accepted(engine.place(lowest));
        return lowest;
    }

    private long count(long lot) {
        return new LotEvents(database.dataSource()).after(lot, 0, 1_000).stream()
                .filter(event -> event.type().equals("BID")).count();
    }

    /** Between half and one and a half times the middle. Half of them are round, so ties happen. */
    private static long near(long middle, Random random) {
        long amount = middle / 2 + random.nextInt((int) middle);
        return random.nextBoolean() ? amount : Math.max(1, amount / 50_00 * 50_00);
    }
}
