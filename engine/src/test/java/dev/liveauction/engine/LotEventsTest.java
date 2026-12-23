package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;

class LotEventsTest extends DatabaseTest {

    @Test
    void returnsWhatHappenedAfterANumberInOrder() {
        TestClock clock = TestClock.stoppedAt(START);
        BiddingEngine engine = new BiddingEngine(database.dataSource(), clock);
        LotEvents events = new LotEvents(database.dataSource());
        long lot = database.newLot(100_00, 0, START, END, 30);
        long ann = database.newBidder();
        long ben = database.newBidder();
        engine.place(bid(lot, ann, 300_00));
        engine.place(bid(lot, ben, 200_00));
        clock.set(END);
        engine.closeDue(10);

        LotEvent first = new LotEvent(lot, 1, "BID", START, 100_00L, ann, 1, END, "OPEN");
        LotEvent second = new LotEvent(lot, 2, "BID", START, 210_00L, ann, 2, END, "OPEN");
        LotEvent third = new LotEvent(lot, 3, "CLOSED", END, 210_00L, ann, 2, END, "SOLD");
        assertThat(events.after(lot, 0, 10)).containsExactly(first, second, third);
        assertThat(events.after(lot, 1, 10)).containsExactly(second, third);
        assertThat(events.after(lot, 0, 2)).containsExactly(first, second);
        assertThat(events.after(lot, 3, 10)).isEmpty();
    }

    @Test
    void tellsListenersAboutAcceptedBidsAndClosing() throws Exception {
        TestClock clock = TestClock.stoppedAt(START);
        BiddingEngine engine = new BiddingEngine(database.dataSource(), clock);
        // Other test runs on this database use the same channel, so the lot needs a number of its own.
        long lot = 1_000_000_000L + System.nanoTime() % 1_000_000_000L;
        database.execute("ALTER TABLE lot ALTER COLUMN id RESTART WITH " + lot);
        assertThat(database.newLot(100_00, 0, START, END, 30)).isEqualTo(lot);

        try (Connection listener = database.dataSource().getConnection();
             Statement statement = listener.createStatement()) {
            statement.execute("LISTEN lot_events");
            engine.place(bid(lot, database.newBidder(), 50_00));
            engine.place(bid(lot, database.newBidder(), 300_00));
            clock.set(END);
            engine.closeDue(10);

            statement.execute("SELECT 1");
            PGNotification[] received = listener.unwrap(PGConnection.class).getNotifications(1_000);
            assertThat(Arrays.stream(received).map(PGNotification::getParameter)
                    .filter(Long.toString(lot)::equals)).hasSize(2);
            statement.execute("UNLISTEN lot_events");
        }
    }
}
