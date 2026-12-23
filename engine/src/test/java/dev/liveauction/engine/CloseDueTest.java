package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloseDueTest extends DatabaseTest {

    private TestClock clock;
    private BiddingEngine engine;
    private long ann;

    @BeforeEach
    void emptyAuction() throws SQLException {
        // closeDue works on every lot in the schema, so each test starts with none.
        database.execute("TRUNCATE lot, bid, lot_event");
        clock = TestClock.stoppedAt(START);
        engine = new BiddingEngine(database.dataSource(), clock);
        ann = database.newBidder();
    }

    @Test
    void closesExactlyAtTheEnd() {
        long lot = database.newLot(100_00, 0, START, END, 30);
        clock.set(END.minus(Duration.ofNanos(1_000)));
        assertThat(engine.closeDue(10)).isZero();
        clock.set(END);
        assertThat(engine.closeDue(10)).isEqualTo(1);
        assertThat(engine.closeDue(10)).isZero();
        assertThat(closedStatus(lot)).isEqualTo("UNSOLD");
        assertRejected(engine.place(bid(lot, ann, 300_00)), Reason.CLOSED);
        assertCorrect(lot);
    }

    @Test
    void soldOnlyWhenTheReserveIsReached() {
        long sold = database.newLot(100_00, 500_00, START, END, 30);
        long unsold = database.newLot(100_00, 500_00, START, END, 30);
        engine.place(bid(sold, ann, 500_00));
        engine.place(bid(unsold, ann, 499_99));
        clock.set(END);
        assertThat(engine.closeDue(10)).isEqualTo(2);
        assertThat(closedStatus(sold)).isEqualTo("SOLD");
        assertThat(closedStatus(unsold)).isEqualTo("UNSOLD");
        assertCorrect(sold);
        assertCorrect(unsold);
    }

    @Test
    void closesTheOldestFirstAndRespectsTheLimit() {
        long later = database.newLot(100_00, 0, START, END.minusSeconds(1), 30);
        long sooner = database.newLot(100_00, 0, START, END.minusSeconds(2), 30);
        clock.set(END);
        assertThat(engine.closeDue(1)).isEqualTo(1);
        assertThat(closedStatus(sooner)).isEqualTo("UNSOLD");
        assertThat(new LotEvents(database.dataSource()).after(later, 0, 10)).isEmpty();
        assertThat(engine.closeDue(1)).isEqualTo(1);
        assertThat(closedStatus(later)).isEqualTo("UNSOLD");
    }

    @Test
    void anExtendedLotStaysOpenUntilItsNewEnd() {
        long lot = database.newLot(100_00, 0, START, END, 30);
        clock.set(END.minusSeconds(1));
        engine.place(bid(lot, ann, 300_00));
        clock.set(END);
        assertThat(engine.closeDue(10)).isZero();
        clock.set(END.plusSeconds(29));
        assertThat(engine.closeDue(10)).isEqualTo(1);
        assertCorrect(lot);
    }

    @Test
    void skipsALotThatSomeoneElseHasLocked() throws Exception {
        long locked = database.newLot(100_00, 0, START, END, 30);
        long free = database.newLot(100_00, 0, START, END, 30);
        clock.set(END);
        try (Connection other = database.dataSource().getConnection(); Statement lock = other.createStatement()) {
            other.setAutoCommit(false);
            lock.execute("SELECT 1 FROM lot WHERE id = " + locked + " FOR UPDATE");
            // In another thread, so an engine that waits for the lock fails here instead of hanging.
            CompletableFuture<Integer> closed = CompletableFuture.supplyAsync(() -> engine.closeDue(10));
            assertThat(closed.get(10, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(closedStatus(free)).isEqualTo("UNSOLD");
            other.rollback();
        }
        assertThat(engine.closeDue(10)).isEqualTo(1);
        assertCorrect(locked);
    }

    private String closedStatus(long lot) {
        List<LotEvent> events = new LotEvents(database.dataSource()).after(lot, 0, 100);
        LotEvent last = events.get(events.size() - 1);
        assertThat(last.type()).isEqualTo("CLOSED");
        return last.status();
    }
}
