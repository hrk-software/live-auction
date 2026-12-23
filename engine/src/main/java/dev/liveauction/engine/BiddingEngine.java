package dev.liveauction.engine;

import dev.liveauction.engine.BidResult.Accepted;
import dev.liveauction.engine.BidResult.Rejected;
import dev.liveauction.engine.BidRules.Lead;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Takes bids and closes lots. The lot row is the lock: bids on one lot happen one after another,
 * bids on different lots do not wait for each other's locks.
 *
 * <p>Needs READ COMMITTED, the PostgreSQL default, so that each statement sees what was committed
 * while this transaction waited for the lock. A stricter level fails with an error, never a wrong result.
 */
public final class BiddingEngine {

    private static final String SELECT_LOT = """
            SELECT id, starting_price_cents, reserve_price_cents, starts_at, ends_at, extension_seconds,
                   status, price_cents, leader_id, leader_max_cents, bid_count, last_seq
            FROM lot
            """;

    private final DataSource dataSource;
    private final Clock clock;

    public BiddingEngine(DataSource dataSource, Clock clock) {
        this.dataSource = dataSource;
        this.clock = clock;
    }

    public BidResult place(PlaceBid bid) {
        if (!BidRules.isValidAmount(bid.maxCents())) {
            return new Rejected(Reason.INVALID_AMOUNT, null);
        }
        return Transactions.run(dataSource, connection -> place(connection, bid));
    }

    private BidResult place(Connection connection, PlaceBid bid) throws SQLException {
        Optional<Lot> found = lockLot(connection, bid.lotId());
        if (found.isEmpty()) {
            return new Rejected(Reason.LOT_NOT_FOUND, null);
        }
        Lot lot = found.get();
        // Only now: the time spent waiting for the lock may have taken us past the end.
        Instant now = now();

        // Before the open/closed check, so a retry after the end still gets its answer.
        Optional<BidResult> earlier = findEarlierAnswer(connection, bid);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        if (now.isBefore(lot.startsAt)) {
            return new Rejected(Reason.NOT_STARTED, null);
        }
        if (!lot.status.equals("OPEN") || !now.isBefore(lot.endsAt)) {
            return new Rejected(Reason.CLOSED, null);
        }
        long minimum = BidRules.minimumBidFor(bid.bidderId(), lot.lead, lot.startingPriceCents);
        if (bid.maxCents() < minimum) {
            return new Rejected(Reason.TOO_LOW, minimum);
        }

        Lead lead = BidRules.next(lot.lead, lot.startingPriceCents, lot.reserveCents,
                bid.bidderId(), bid.maxCents());
        Instant endsAt = BidRules.endAfterBid(lot.endsAt, now, lot.extension);
        long seq = lot.lastSeq + 1;
        int bidCount = lot.bidCount + 1;

        if (!insertBid(connection, bid, seq, now, lead, endsAt)) {
            return new Rejected(Reason.REQUEST_ID_REUSED, null);
        }
        insertEvent(connection, new LotEvent(lot.id, seq, "BID", now, lead.priceCents(), lead.bidderId(),
                bidCount, endsAt, "OPEN"));
        updateLot(connection, lot.id, lead, endsAt, bidCount, seq);
        notifyListeners(connection, lot.id);
        return new Accepted(lot.id, seq, lead.priceCents(), lead.bidderId() == bid.bidderId(), endsAt, false);
    }

    /**
     * Closes up to {@code limit} lots whose time is up and returns how many it closed.
     * Safe to run in several app instances at once: SKIP LOCKED makes each one take different lots.
     */
    public int closeDue(int limit) {
        return Transactions.run(dataSource, connection -> {
            Instant now = now();
            List<Lot> dueLots = lockDueLots(connection, now, limit);
            for (Lot lot : dueLots) {
                close(connection, lot, now);
            }
            return dueLots.size();
        });
    }

    private void close(Connection connection, Lot lot, Instant now) throws SQLException {
        String status = BidRules.isSold(lot.lead, lot.reserveCents) ? "SOLD" : "UNSOLD";
        long seq = lot.lastSeq + 1;
        Long price = lot.lead == null ? null : lot.lead.priceCents();
        Long leaderId = lot.lead == null ? null : lot.lead.bidderId();

        insertEvent(connection, new LotEvent(lot.id, seq, "CLOSED", now, price, leaderId,
                lot.bidCount, lot.endsAt, status));
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE lot SET status = ?, last_seq = ? WHERE id = ?")) {
            update.setString(1, status);
            update.setLong(2, seq);
            update.setLong(3, lot.id);
            update.executeUpdate();
        }
        notifyListeners(connection, lot.id);
    }

    /** PostgreSQL stores microseconds. Cutting here keeps answers and stored rows exactly equal. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Optional<Lot> lockLot(Connection connection, long lotId) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(SELECT_LOT + "WHERE id = ? FOR UPDATE")) {
            select.setLong(1, lotId);
            try (ResultSet row = select.executeQuery()) {
                return row.next() ? Optional.of(Lot.read(row)) : Optional.empty();
            }
        }
    }

    /**
     * If a bid moved the end while this query ran, PostgreSQL checks the WHERE again on the new row
     * after it gets the lock, so a lot that was just extended is not returned.
     */
    private static List<Lot> lockDueLots(Connection connection, Instant now, int limit) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(SELECT_LOT + """
                WHERE status = 'OPEN' AND ends_at <= ?
                ORDER BY ends_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """)) {
            select.setObject(1, SqlTime.toSql(now));
            select.setInt(2, limit);
            try (ResultSet row = select.executeQuery()) {
                List<Lot> lots = new ArrayList<>();
                while (row.next()) {
                    lots.add(Lot.read(row));
                }
                return lots;
            }
        }
    }

    private static Optional<BidResult> findEarlierAnswer(Connection connection, PlaceBid bid) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT lot_id, max_cents, seq, price_after, leader_after, ends_after
                FROM bid
                WHERE bidder_id = ? AND request_id = ?
                """)) {
            select.setLong(1, bid.bidderId());
            select.setObject(2, bid.requestId());
            try (ResultSet row = select.executeQuery()) {
                if (!row.next()) {
                    return Optional.empty();
                }
                if (row.getLong("lot_id") != bid.lotId() || row.getLong("max_cents") != bid.maxCents()) {
                    return Optional.of(new Rejected(Reason.REQUEST_ID_REUSED, null));
                }
                return Optional.of(new Accepted(bid.lotId(), row.getLong("seq"), row.getLong("price_after"),
                        row.getLong("leader_after") == bid.bidderId(), SqlTime.read(row, "ends_after"), true));
            }
        }
    }

    /**
     * Returns false if the request id is already taken. The lot lock does not cover this case: the same
     * id can be sent to two lots at the same moment, and then the unique constraint picks one winner.
     */
    private static boolean insertBid(Connection connection, PlaceBid bid, long seq, Instant now, Lead lead,
                                     Instant endsAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO bid (lot_id, bidder_id, request_id, max_cents, seq, placed_at,
                                 price_after, leader_after, ends_after)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (bidder_id, request_id) DO NOTHING
                """)) {
            insert.setLong(1, bid.lotId());
            insert.setLong(2, bid.bidderId());
            insert.setObject(3, bid.requestId());
            insert.setLong(4, bid.maxCents());
            insert.setLong(5, seq);
            insert.setObject(6, SqlTime.toSql(now));
            insert.setLong(7, lead.priceCents());
            insert.setLong(8, lead.bidderId());
            insert.setObject(9, SqlTime.toSql(endsAt));
            return insert.executeUpdate() == 1;
        }
    }

    private static void insertEvent(Connection connection, LotEvent event) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO lot_event (lot_id, seq, type, at, price_cents, leader_id, bid_count, ends_at, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            insert.setLong(1, event.lotId());
            insert.setLong(2, event.seq());
            insert.setString(3, event.type());
            insert.setObject(4, SqlTime.toSql(event.at()));
            insert.setObject(5, event.priceCents(), Types.BIGINT);
            insert.setObject(6, event.leaderId(), Types.BIGINT);
            insert.setInt(7, event.bidCount());
            insert.setObject(8, SqlTime.toSql(event.endsAt()));
            insert.setString(9, event.status());
            insert.executeUpdate();
        }
    }

    private static void updateLot(Connection connection, long lotId, Lead lead, Instant endsAt, int bidCount,
                                  long seq) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement("""
                UPDATE lot
                SET price_cents = ?, leader_id = ?, leader_max_cents = ?, ends_at = ?, bid_count = ?, last_seq = ?
                WHERE id = ?
                """)) {
            update.setLong(1, lead.priceCents());
            update.setLong(2, lead.bidderId());
            update.setLong(3, lead.maxCents());
            update.setObject(4, SqlTime.toSql(endsAt));
            update.setInt(5, bidCount);
            update.setLong(6, seq);
            update.setLong(7, lotId);
            update.executeUpdate();
        }
    }

    /** PostgreSQL delivers this only if the transaction commits. */
    private static void notifyListeners(Connection connection, long lotId) throws SQLException {
        try (PreparedStatement notify = connection.prepareStatement("SELECT pg_notify('lot_events', ?)")) {
            notify.setString(1, Long.toString(lotId));
            notify.execute();
        }
    }

    /** The locked lot row. {@code lead} is null before the first bid. */
    private record Lot(long id, long startingPriceCents, long reserveCents, Instant startsAt, Instant endsAt,
                       Duration extension, String status, Lead lead, int bidCount, long lastSeq) {

        static Lot read(ResultSet row) throws SQLException {
            Long leaderId = row.getObject("leader_id", Long.class);
            Lead lead = leaderId == null ? null
                    : new Lead(leaderId, row.getLong("leader_max_cents"), row.getLong("price_cents"));
            return new Lot(row.getLong("id"), row.getLong("starting_price_cents"),
                    row.getLong("reserve_price_cents"), SqlTime.read(row, "starts_at"),
                    SqlTime.read(row, "ends_at"), Duration.ofSeconds(row.getInt("extension_seconds")),
                    row.getString("status"), lead, row.getInt("bid_count"), row.getLong("last_seq"));
        }
    }
}
