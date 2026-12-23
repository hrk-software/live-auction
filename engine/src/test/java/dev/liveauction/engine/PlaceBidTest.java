package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.liveauction.engine.BidResult.Accepted;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** One bidder at a time: every answer the engine can give, and what it stores. */
class PlaceBidTest extends DatabaseTest {

    private static final Duration ONE_MICRO = Duration.ofNanos(1_000);

    private TestClock clock;
    private BiddingEngine engine;
    private long lot;
    private long ann;
    private long ben;

    @BeforeEach
    void newAuction() {
        clock = TestClock.stoppedAt(START);
        engine = new BiddingEngine(database.dataSource(), clock);
        lot = database.newLot(100_00, 0, START, END, 30);
        ann = database.newBidder();
        ben = database.newBidder();
    }

    @Test
    void firstBidLeadsAtTheStartingPrice() {
        assertThat(engine.place(bid(lot, ann, 300_00)))
                .isEqualTo(new Accepted(lot, 1, 100_00, true, END, false));
        assertCorrect(lot);
    }

    @Test
    void bidBelowTheLeadersMaximumCountsButDoesNotLead() {
        engine.place(bid(lot, ann, 300_00));
        assertThat(engine.place(bid(lot, ben, 200_00)))
                .isEqualTo(new Accepted(lot, 2, 210_00, false, END, false));
        assertCorrect(lot);
    }

    @Test
    void tieStaysWithTheEarlierBidder() {
        engine.place(bid(lot, ann, 300_00));
        assertThat(engine.place(bid(lot, ben, 300_00)))
                .isEqualTo(new Accepted(lot, 2, 300_00, false, END, false));
        assertCorrect(lot);
    }

    /** After a tie the price is the full maximum. A raise by the leader must still not move it. */
    @Test
    void leaderRaisesAfterATie() {
        engine.place(bid(lot, ann, 300_00));
        engine.place(bid(lot, ben, 300_00));
        assertThat(accepted(engine.place(bid(lot, ann, 900_00))).priceCents()).isEqualTo(300_00);
        assertCorrect(lot);
    }

    @Test
    void minimumIsReturnedWhenABidIsTooLow() {
        assertTooLow(engine.place(bid(lot, ann, 99_99)), 100_00);
        accepted(engine.place(bid(lot, ann, 300_00)));
        assertTooLow(engine.place(bid(lot, ben, 109_99)), 110_00);
        assertTooLow(engine.place(bid(lot, ann, 300_00)), 300_01);
        accepted(engine.place(bid(lot, ben, 110_00)));
        accepted(engine.place(bid(lot, ann, 300_01)));
        assertCorrect(lot);
    }

    @Test
    void reserveIsReachedStepByStep() {
        long reserved = database.newLot(100_00, 500_00, START, END, 30);
        assertThat(accepted(engine.place(bid(reserved, ann, 200_00))).priceCents()).isEqualTo(100_00);
        assertThat(accepted(engine.place(bid(reserved, ann, 499_99))).priceCents()).isEqualTo(100_00);
        assertTooLow(engine.place(bid(reserved, ben, 109_99)), 110_00);
        assertThat(accepted(engine.place(bid(reserved, ben, 110_00))).priceCents()).isEqualTo(120_00);
        assertThat(accepted(engine.place(bid(reserved, ann, 700_00))).priceCents()).isEqualTo(500_00);
        assertThat(accepted(engine.place(bid(reserved, ben, 600_00))).priceCents()).isEqualTo(625_00);
        assertCorrect(reserved);
    }

    /** Two very different maximums, both below the reserve, must look exactly the same to the public. */
    @Test
    void belowTheReserveThePriceDoesNotRevealTheMaximum() {
        long lowMax = database.newLot(100_00, 5_000_00, START, END, 30);
        long highMax = database.newLot(100_00, 5_000_00, START, END, 30);
        engine.place(bid(lowMax, ann, 150_00));
        engine.place(bid(highMax, ann, 4_999_99));

        LotEvents events = new LotEvents(database.dataSource());
        for (long reserved : new long[] {lowMax, highMax}) {
            assertThat(events.after(reserved, 0, 10)).containsExactly(
                    new LotEvent(reserved, 1, "BID", START, 100_00L, ann, 1, END, "OPEN"));
            assertTooLow(engine.place(bid(reserved, ben, 109_99)), 110_00);
            assertCorrect(reserved);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, BidRules.MAX_BID_CENTS + 1})
    void impossibleAmountsAreRefused(long amount) {
        assertRejected(engine.place(bid(lot, ann, amount)), Reason.INVALID_AMOUNT);
    }

    @Test
    void largestAllowedBidIsAccepted() {
        accepted(engine.place(bid(lot, ann, BidRules.MAX_BID_CENTS)));
        accepted(engine.place(bid(lot, ben, BidRules.MAX_BID_CENTS)));
        assertCorrect(lot);
    }

    @Test
    void unknownLot() {
        assertRejected(engine.place(bid(-1, ann, 300_00)), Reason.LOT_NOT_FOUND);
    }

    @Test
    void unknownBidderIsAnErrorAndSavesNothing() {
        assertThatThrownBy(() -> engine.place(bid(lot, -1, 300_00))).isInstanceOf(EngineException.class);
        assertThat(accepted(engine.place(bid(lot, ann, 300_00))).seq()).isEqualTo(1);
        assertCorrect(lot);
    }

    @Test
    void biddingOpensExactlyAtTheStart() {
        clock.set(START.minus(ONE_MICRO));
        assertRejected(engine.place(bid(lot, ann, 300_00)), Reason.NOT_STARTED);
        clock.set(START);
        accepted(engine.place(bid(lot, ann, 300_00)));
        assertCorrect(lot);
    }

    @Test
    void biddingStopsExactlyAtTheEnd() {
        clock.set(END);
        assertRejected(engine.place(bid(lot, ann, 300_00)), Reason.CLOSED);
        clock.set(END.minus(ONE_MICRO));
        accepted(engine.place(bid(lot, ann, 300_00)));
        assertCorrect(lot);
    }

    /** PostgreSQL would round this time up to the end itself. The engine must cut it instead. */
    @Test
    void nanosecondsBeforeTheEndAreStillBeforeTheEnd() {
        long noExtension = database.newLot(100_00, 0, START, END, 0);
        clock.set(END.minusNanos(1));
        accepted(engine.place(bid(noExtension, ann, 300_00)));
        assertCorrect(noExtension);
    }

    @Test
    void lateBidsKeepMovingTheEnd() {
        clock.set(END.minusSeconds(30));
        assertThat(accepted(engine.place(bid(lot, ann, 300_00))).endsAt()).isEqualTo(END);
        clock.set(END.minusSeconds(10));
        assertThat(accepted(engine.place(bid(lot, ben, 400_00))).endsAt()).isEqualTo(END.plusSeconds(20));
        clock.set(END.plusSeconds(19));
        assertThat(accepted(engine.place(bid(lot, ann, 500_00))).endsAt()).isEqualTo(END.plusSeconds(49));
        clock.set(END.plusSeconds(49));
        assertRejected(engine.place(bid(lot, ben, 900_00)), Reason.CLOSED);
        assertCorrect(lot);
    }

    @Test
    void aTooLowBidDoesNotMoveTheEnd() throws Exception {
        engine.place(bid(lot, ann, 300_00));
        clock.set(END.minusSeconds(1));
        assertTooLow(engine.place(bid(lot, ben, 100_00)), 110_00);
        assertThat(database.number("SELECT count(*) FROM lot WHERE id = " + lot + " AND ends_at = '" + END + "'"))
                .isEqualTo(1);
    }

    @Test
    void retryGetsTheFirstAnswerEvenAfterBeingOutbid() {
        PlaceBid request = bid(lot, ann, 300_00);
        engine.place(request);
        engine.place(bid(lot, ben, 900_00));
        assertThat(engine.place(request)).isEqualTo(new Accepted(lot, 1, 100_00, true, END, true));
        assertCorrect(lot);
    }

    @Test
    void retryAfterTheEndStillGetsTheFirstAnswer() {
        // A real clock has nanoseconds, so this also checks that both answers have the same end time.
        clock.set(END.minusNanos(5_000_123));
        PlaceBid request = bid(lot, ann, 300_00);
        Accepted first = accepted(engine.place(request));

        clock.set(first.endsAt());
        Accepted timeIsUp = accepted(engine.place(request));
        engine.closeDue(100);
        Accepted closed = accepted(engine.place(request));

        assertThat(timeIsUp).isEqualTo(new Accepted(lot, 1, 100_00, true, first.endsAt(), true));
        assertThat(closed).isEqualTo(timeIsUp);
        assertCorrect(lot);
    }

    @Test
    void sameRequestIdWithOtherContentIsRefused() {
        UUID id = UUID.randomUUID();
        long otherLot = database.newLot(100_00, 0, START, END, 30);
        accepted(engine.place(new PlaceBid(lot, ann, 300_00, id)));
        assertRejected(engine.place(new PlaceBid(lot, ann, 400_00, id)), Reason.REQUEST_ID_REUSED);
        assertRejected(engine.place(new PlaceBid(otherLot, ann, 300_00, id)), Reason.REQUEST_ID_REUSED);
        assertCorrect(lot);
        assertCorrect(otherLot);
    }

    @Test
    void requestIdsBelongToOneBidder() {
        UUID id = UUID.randomUUID();
        accepted(engine.place(new PlaceBid(lot, ann, 300_00, id)));
        assertThat(accepted(engine.place(new PlaceBid(lot, ben, 400_00, id))).replayed()).isFalse();
        assertCorrect(lot);
    }

    /** Only accepted bids are saved, so a refused request can be sent again later. */
    @Test
    void refusedRequestIsJudgedAgain() {
        PlaceBid request = bid(lot, ann, 300_00);
        clock.set(START.minusSeconds(1));
        assertRejected(engine.place(request), Reason.NOT_STARTED);
        clock.set(START);
        assertThat(accepted(engine.place(request)).replayed()).isFalse();
    }

    @Test
    void secretMaximumIsNotInTheRequestText() {
        assertThat(bid(lot, ann, 123_456_78).toString()).doesNotContain("12345678");
    }
}
