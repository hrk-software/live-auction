package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.liveauction.engine.BidRules.Lead;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BidRulesTest {

    private static final long STARTING = 100_00;
    private static final long NO_RESERVE = 0;
    private static final long ANN = 1;
    private static final long BEN = 2;

    @ParameterizedTest(name = "at {0} cents the step is {1}")
    @CsvSource({
        "1, 500", "9999, 500",
        "10000, 1000", "49999, 1000",
        "50000, 2500", "99999, 2500",
        "100000, 5000", "499999, 5000",
        "500000, 10000", "999999, 10000",
        "1000000, 25000", "10000000000, 25000"
    })
    void incrementChangesExactlyAtEachBoundary(long price, long increment) {
        assertThat(BidRules.increment(price)).isEqualTo(increment);
    }

    @ParameterizedTest(name = "{0} cents is valid: {1}")
    @CsvSource({"-1, false", "0, false", "1, true", "10000000000, true", "10000000001, false"})
    void amountMustBePositiveAndAtMostTheLimit(long amount, boolean valid) {
        assertThat(BidRules.isValidAmount(amount)).isEqualTo(valid);
    }

    @Test
    void minimumIsTheStartingPriceThenOneStepUp() {
        assertThat(BidRules.minimumBid(STARTING, null)).isEqualTo(100_00);
        assertThat(BidRules.minimumBid(STARTING, 100_00L)).isEqualTo(110_00);
        assertThat(BidRules.minimumBidFor(BEN, null, STARTING)).isEqualTo(100_00);
        assertThat(BidRules.minimumBidFor(BEN, new Lead(ANN, 300_00, 100_00), STARTING)).isEqualTo(110_00);
    }

    @Test
    void leaderMustBeatTheirOwnMaximum() {
        assertThat(BidRules.minimumBidFor(ANN, new Lead(ANN, 300_00, 100_00), STARTING)).isEqualTo(300_01);
    }

    @Test
    void firstBidPaysTheStartingPrice() {
        assertThat(next(null, ANN, 300_00)).isEqualTo(new Lead(ANN, 300_00, 100_00));
    }

    @Test
    void leaderRaisingTheirMaximumDoesNotRaiseThePrice() {
        assertThat(next(new Lead(ANN, 300_00, 150_00), ANN, 900_00)).isEqualTo(new Lead(ANN, 900_00, 150_00));
    }

    @Test
    void higherBidLeadsOneStepAboveTheOldMaximum() {
        assertThat(next(new Lead(ANN, 300_00, 100_00), BEN, 900_00)).isEqualTo(new Lead(BEN, 900_00, 310_00));
    }

    @Test
    void higherBidNeverPaysMoreThanItsOwnMaximum() {
        assertThat(next(new Lead(ANN, 300_00, 100_00), BEN, 300_01)).isEqualTo(new Lead(BEN, 300_01, 300_01));
    }

    @Test
    void earlierBidderKeepsTheLeadOnATie() {
        assertThat(next(new Lead(ANN, 300_00, 100_00), BEN, 300_00)).isEqualTo(new Lead(ANN, 300_00, 300_00));
    }

    @Test
    void lowerBidMakesTheLeaderPayOneStepAboveIt() {
        assertThat(next(new Lead(ANN, 300_00, 100_00), BEN, 200_00)).isEqualTo(new Lead(ANN, 300_00, 210_00));
    }

    @Test
    void lowerBidNeverMakesTheLeaderPayMoreThanTheirMaximum() {
        assertThat(next(new Lead(ANN, 300_00, 100_00), BEN, 295_00)).isEqualTo(new Lead(ANN, 300_00, 300_00));
    }

    @ParameterizedTest(name = "first bid of {0} with a reserve of 50000 costs {1}")
    @CsvSource({"49999, 10000", "50000, 50000", "50001, 50000"})
    void leaderPaysTheReserveOnlyIfTheirMaximumCoversIt(long max, long price) {
        assertThat(BidRules.next(null, STARTING, 500_00, ANN, max)).isEqualTo(new Lead(ANN, max, price));
    }

    @Test
    void leaderCanReachTheReserveByRaisingTheirOwnMaximum() {
        Lead below = BidRules.next(null, STARTING, 500_00, ANN, 200_00);
        assertThat(below).isEqualTo(new Lead(ANN, 200_00, 100_00));
        assertThat(BidRules.next(below, STARTING, 500_00, ANN, 800_00)).isEqualTo(new Lead(ANN, 800_00, 500_00));
    }

    @Test
    void belowTheReserveOrdinaryBiddingSetsThePrice() {
        Lead ann = BidRules.next(null, STARTING, 900_00, ANN, 300_00);
        Lead stillAnn = BidRules.next(ann, STARTING, 900_00, BEN, 200_00);
        assertThat(stillAnn).isEqualTo(new Lead(ANN, 300_00, 210_00));
        assertThat(BidRules.next(stillAnn, STARTING, 900_00, BEN, 800_00)).isEqualTo(new Lead(BEN, 800_00, 310_00));
    }

    @Test
    void reserveNoLongerMattersWhenThePriceIsAboveIt() {
        assertThat(BidRules.next(new Lead(ANN, 800_00, 500_00), STARTING, 500_00, BEN, 700_00))
                .isEqualTo(new Lead(ANN, 800_00, 725_00));
    }

    @ParameterizedTest(name = "{0} s before the end with a {1} s extension, the end moves by {2} s")
    @CsvSource({"31, 30, 0", "30, 30, 0", "29, 30, 1", "1, 30, 29", "1, 0, 0"})
    void endMovesOnlyWhenLessThanTheExtensionIsLeft(long secondsLeft, long extension, long movedBy) {
        Instant end = Instant.parse("2030-01-01T11:00:00Z");
        assertThat(BidRules.endAfterBid(end, end.minusSeconds(secondsLeft), Duration.ofSeconds(extension)))
                .isEqualTo(end.plusSeconds(movedBy));
    }

    @Test
    void soldOnlyWithALeaderAtOrAboveTheReserve() {
        assertThat(BidRules.isSold(null, NO_RESERVE)).isFalse();
        assertThat(BidRules.isSold(new Lead(ANN, 499_99, 499_99), 500_00)).isFalse();
        assertThat(BidRules.isSold(new Lead(ANN, 900_00, 500_00), 500_00)).isTrue();
    }

    private static Lead next(Lead lead, long bidder, long max) {
        return BidRules.next(lead, STARTING, NO_RESERVE, bidder, max);
    }
}
