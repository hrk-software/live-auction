package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** An audit that never complains proves nothing, so this breaks good data in many ways. */
class LotAuditTest extends DatabaseTest {

    private TestClock clock;
    private BiddingEngine engine;
    private long lot;
    private long ann;
    private long ben;

    /** Three bids: Ann leads at 100, Ben at 310, then Ann again at 510. */
    @BeforeEach
    void goodLot() {
        clock = TestClock.stoppedAt(START);
        engine = new BiddingEngine(database.dataSource(), clock);
        lot = database.newLot(100_00, 0, START, END, 30);
        ann = database.newBidder();
        ben = database.newBidder();
        accepted(engine.place(bid(lot, ann, 300_00)));
        accepted(engine.place(bid(lot, ben, 490_00)));
        clock.set(END.minusSeconds(10));
        accepted(engine.place(bid(lot, ann, 900_00)));
        assertCorrect(lot);
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', textBlock = """
            UPDATE bid SET price_after = price_after + 1 WHERE seq = 2      | bid 2 price is 31001 but should be 31000
            UPDATE bid SET price_after = 9000 WHERE seq = 2                 | bid 2 made the price fall
            UPDATE bid SET price_after = 90001 WHERE seq = 3                | bid 3 has a price above the leader's maximum
            UPDATE bid SET leader_after = $ann WHERE seq = 2                | bid 2 leader is $ann but should be $ben
            UPDATE bid SET seq = 4 WHERE seq = 3                            | bid 4 seq is 4 but should be 3
            DELETE FROM bid WHERE seq = 2                                   | bid 3 seq is 3 but should be 2
            UPDATE bid SET max_cents = 10999 WHERE seq = 2                  | bid 2 was too low to be accepted
            UPDATE bid SET max_cents = 9999 WHERE seq = 1                   | bid 1 was too low to be accepted
            UPDATE bid SET bidder_id = $ann WHERE seq = 2; UPDATE bid SET max_cents = 30000 WHERE seq = 2 | bid 2 was too low to be accepted
            UPDATE bid SET placed_at = placed_at - interval '1 s' WHERE seq = 1 | bid 1 came before the start
            UPDATE bid SET placed_at = ends_after WHERE seq = 1             | bid 1 came at or after the end
            UPDATE bid SET ends_after = placed_at + interval '29 s' WHERE seq = 1 | bid 1 did not extend the end
            UPDATE bid SET placed_at = '2030-01-01T11:00:00Z' WHERE seq = 3 | bid 3 came at or after the end
            UPDATE bid SET ends_after = '2030-01-01T11:00:00Z' WHERE seq = 3 | bid 3 end is 2030-01-01T11:00:00Z but should be 2030-01-01T11:00:20Z
            DELETE FROM lot_event WHERE seq = 3                             | there are 3 bids but 2 BID events
            DELETE FROM bid WHERE seq = 3                                   | event 3 has no bid
            UPDATE lot_event SET price_cents = 1 WHERE seq = 2              | event 2 is
            UPDATE lot_event SET type = 'CLOSED' WHERE seq = 1              | event 1 closed the lot but is not the last
            UPDATE lot SET price_cents = 1                                  | lot price is 1 but should be 50000
            UPDATE lot SET leader_id = $ben                                 | lot leader is $ben but should be $ann
            UPDATE lot SET leader_max_cents = leader_max_cents + 1          | lot leader maximum does not match the bids
            UPDATE lot SET bid_count = 2                                    | lot bid count is 2 but should be 3
            UPDATE lot SET last_seq = 9                                     | lot last seq is 9 but should be 3
            UPDATE lot SET ends_at = ends_at + interval '1 s'               | lot end does not match the last bid
            UPDATE lot SET status = 'SOLD'                                  | lot status is SOLD but should be OPEN
            """)
    void findsDamagedRows(String damage, String expected) throws SQLException {
        damage(damage);
        assertThat(audit.check(lot)).anyMatch(problem -> problem.startsWith(names(expected)));
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', textBlock = """
            UPDATE lot SET status = 'UNSOLD'                                | lot status is UNSOLD but should be SOLD
            UPDATE lot SET reserve_price_cents = 60000                      | lot status is SOLD but should be UNSOLD
            UPDATE lot SET last_seq = 3                                     | lot last seq is 3 but should be 4
            UPDATE lot_event SET at = at - interval '1 s' WHERE seq = 4     | lot closed before its end
            UPDATE lot_event SET seq = 5 WHERE seq = 4                      | closed event is
            DELETE FROM lot_event WHERE seq = 4                             | lot status is SOLD but should be OPEN
            """)
    void findsDamagedRowsOnAClosedLot(String damage, String expected) throws SQLException {
        clock.set(END.plusSeconds(20));
        engine.closeDue(Integer.MAX_VALUE);
        assertCorrect(lot);
        damage(damage);
        assertThat(audit.check(lot)).anyMatch(problem -> problem.startsWith(expected));
    }

    @Test
    void findsARequestThatCountedTwice() throws SQLException {
        // The database forbids this, so the constraint has to go first.
        try (TestDatabase unprotected = TestDatabase.forTests()) {
            unprotected.execute("ALTER TABLE bid DROP CONSTRAINT bid_bidder_id_request_id_key");
            long bidder = unprotected.newBidder();
            long damaged = unprotected.newLot(100_00, 0, START, END, 30);
            unprotected.execute("""
                    INSERT INTO bid (lot_id, bidder_id, request_id, max_cents, seq, placed_at, price_after,
                                     leader_after, ends_after)
                    SELECT %d, %d, '00000000-0000-0000-0000-000000000001', 30000 + seq, seq,
                           '2030-01-01T10:00:00Z', 10000, %d, '2030-01-01T11:00:00Z'
                    FROM generate_series(1, 2) AS seq
                    """.formatted(damaged, bidder, bidder));
            assertThat(new LotAudit(unprotected.dataSource()).check(damaged))
                    .contains("bid 2 counts a request twice")
                    .doesNotContain("bid 1 counts a request twice");
        }
    }

    @Test
    void lotWithoutBidsIsCorrect() {
        assertCorrect(database.newLot(100_00, 0, START, END, 30));
    }

    @Test
    void reportsAMissingLot() {
        assertThat(audit.check(-1)).containsExactly("lot -1 does not exist");
    }

    /** Runs the statements against this test's lot only. */
    private void damage(String sql) throws SQLException {
        for (String statement : names(sql).split(";")) {
            String key = statement.contains(" lot SET") ? "id" : "lot_id";
            String link = statement.contains("WHERE") ? " AND " : " WHERE ";
            database.execute(statement + link + key + " = " + lot);
        }
    }

    private String names(String text) {
        return text.replace("$ann", Long.toString(ann)).replace("$ben", Long.toString(ben));
    }
}
