package dev.liveauction.bench;

import dev.liveauction.engine.BidResult;
import dev.liveauction.engine.BidResult.Accepted;
import dev.liveauction.engine.BidResult.Rejected;
import dev.liveauction.engine.BidRules;
import dev.liveauction.engine.BidRules.Lead;
import dev.liveauction.engine.PlaceBid;
import dev.liveauction.engine.Reason;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;

/**
 * Two ways to take a bid without locking the lot first, only for comparison. Both run the same
 * statements as the real engine. The naive one saves whatever it worked out, even if the lot changed
 * after it was read. The optimistic one saves only if {@code last_seq} is unchanged, else starts again.
 */
final class UnlockedEngine {

    private final DataSource dataSource;
    private final boolean checkVersion;
    private final AtomicLong retries = new AtomicLong();

    UnlockedEngine(DataSource dataSource, boolean checkVersion) {
        this.dataSource = dataSource;
        this.checkVersion = checkVersion;
    }

    long retries() {
        return retries.get();
    }

    BidResult place(PlaceBid bid) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            BidResult result = tryOnce(connection, bid);
            while (result == null) {
                connection.rollback();
                retries.incrementAndGet();
                result = tryOnce(connection, bid);
            }
            connection.commit();
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns null if another bid changed the lot in between. */
    private BidResult tryOnce(Connection connection, PlaceBid bid) throws SQLException {
        Lead lead;
        long startingPrice;
        long reserve;
        long lastSeq;
        int bidCount;
        Instant endsAt;
        Duration extension;
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT id, starting_price_cents, reserve_price_cents, starts_at, ends_at, extension_seconds,
                       status, price_cents, leader_id, leader_max_cents, bid_count, last_seq
                FROM lot
                WHERE id = ?
                """)) {
            select.setLong(1, bid.lotId());
            try (ResultSet row = select.executeQuery()) {
                row.next();
                Long leaderId = row.getObject("leader_id", Long.class);
                lead = leaderId == null ? null
                        : new Lead(leaderId, row.getLong("leader_max_cents"), row.getLong("price_cents"));
                startingPrice = row.getLong("starting_price_cents");
                reserve = row.getLong("reserve_price_cents");
                lastSeq = row.getLong("last_seq");
                bidCount = row.getInt("bid_count");
                endsAt = row.getObject("ends_at", OffsetDateTime.class).toInstant();
                extension = Duration.ofSeconds(row.getInt("extension_seconds"));
            }
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        findEarlierAnswer(connection, bid);

        long minimum = BidRules.minimumBidFor(bid.bidderId(), lead, startingPrice);
        if (bid.maxCents() < minimum) {
            return new Rejected(Reason.TOO_LOW, minimum);
        }
        Lead next = BidRules.next(lead, startingPrice, reserve, bid.bidderId(), bid.maxCents());
        Instant newEnd = BidRules.endAfterBid(endsAt, now, extension);
        long seq = lastSeq + 1;

        // The lot goes first, so a lost race costs as little as possible.
        if (!updateLot(connection, bid.lotId(), next, newEnd, bidCount + 1, seq)) {
            return null;
        }
        insertBid(connection, bid, seq, now, next, newEnd);
        insertEvent(connection, bid.lotId(), seq, now, next, bidCount + 1, newEnd);
        try (PreparedStatement notify = connection.prepareStatement("SELECT pg_notify('lot_events', ?)")) {
            notify.setString(1, Long.toString(bid.lotId()));
            notify.execute();
        }
        return new Accepted(bid.lotId(), seq, next.priceCents(), next.bidderId() == bid.bidderId(), newEnd, false);
    }

    /** The benchmark never repeats a request, but the real engine pays for this lookup, so this does too. */
    private static void findEarlierAnswer(Connection connection, PlaceBid bid) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT lot_id, max_cents, seq, price_after, leader_after, ends_after
                FROM bid
                WHERE bidder_id = ? AND request_id = ?
                """)) {
            select.setLong(1, bid.bidderId());
            select.setObject(2, bid.requestId());
            select.executeQuery();
        }
    }

    private boolean updateLot(Connection connection, long lotId, Lead lead, Instant endsAt, int bidCount, long seq)
            throws SQLException {
        String sql = """
                UPDATE lot
                SET price_cents = ?, leader_id = ?, leader_max_cents = ?, ends_at = ?, bid_count = ?, last_seq = ?
                WHERE id = ?
                """ + (checkVersion ? "AND last_seq = ?" : "");
        try (PreparedStatement update = connection.prepareStatement(sql)) {
            update.setLong(1, lead.priceCents());
            update.setLong(2, lead.bidderId());
            update.setLong(3, lead.maxCents());
            update.setObject(4, endsAt.atOffset(ZoneOffset.UTC));
            update.setInt(5, bidCount);
            update.setLong(6, seq);
            update.setLong(7, lotId);
            if (checkVersion) {
                update.setLong(8, seq - 1);
            }
            return update.executeUpdate() == 1;
        }
    }

    private static void insertBid(Connection connection, PlaceBid bid, long seq, Instant now, Lead lead,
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
            insert.setObject(6, now.atOffset(ZoneOffset.UTC));
            insert.setLong(7, lead.priceCents());
            insert.setLong(8, lead.bidderId());
            insert.setObject(9, endsAt.atOffset(ZoneOffset.UTC));
            insert.executeUpdate();
        }
    }

    private static void insertEvent(Connection connection, long lotId, long seq, Instant now, Lead lead,
                                    int bidCount, Instant endsAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO lot_event (lot_id, seq, type, at, price_cents, leader_id, bid_count, ends_at, status)
                VALUES (?, ?, 'BID', ?, ?, ?, ?, ?, 'OPEN')
                """)) {
            insert.setLong(1, lotId);
            insert.setLong(2, seq);
            insert.setObject(3, now.atOffset(ZoneOffset.UTC));
            insert.setLong(4, lead.priceCents());
            insert.setLong(5, lead.bidderId());
            insert.setInt(6, bidCount);
            insert.setObject(7, endsAt.atOffset(ZoneOffset.UTC));
            insert.executeUpdate();
        }
    }
}
