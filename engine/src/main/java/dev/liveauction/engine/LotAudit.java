package dev.liveauction.engine;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;

/**
 * Replays every bid on a lot and compares the result with what the engine stored.
 *
 * <p>It does not use {@link BidRules} on purpose, so a mistake there cannot hide here. BidRules moves
 * from one state to the next; this class looks at all bids so far each time. That is slower but simpler.
 *
 * <p>One thing it cannot see: the lot keeps only its current end time, so whether the very first bid
 * came before the original end can be checked only when that bid did not extend the lot.
 */
public final class LotAudit {

    private static final long[] PRICE_BANDS = {100_00, 500_00, 1_000_00, 5_000_00, 10_000_00};
    private static final long[] STEPS = {5_00, 10_00, 25_00, 50_00, 100_00, 250_00};

    private final DataSource dataSource;

    public LotAudit(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** Returns one line for every broken truth. An empty list means the lot is correct. */
    public List<String> check(long lotId) {
        return Transactions.run(dataSource, connection -> {
            // One snapshot for all three tables, so bids that arrive meanwhile cause no false alarm.
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY");
            }
            LotRow lot = readLot(connection, lotId);
            if (lot == null) {
                return List.of("lot " + lotId + " does not exist");
            }
            List<BidRow> bids = readBids(connection, lotId);
            List<LotEvent> events = LotEvents.read(connection, lotId, 0, Integer.MAX_VALUE);

            Report report = new Report();
            checkBids(report, lot, bids);
            checkEvents(report, bids, events);
            checkLotRow(report, lot, bids, events);
            return report.problems;
        });
    }

    private static void checkBids(Report report, LotRow lot, List<BidRow> bids) {
        Set<String> requests = new HashSet<>();
        long price = 0;
        for (int i = 0; i < bids.size(); i++) {
            BidRow bid = bids.get(i);
            BidRow previous = i == 0 ? null : bids.get(i - 1);
            BidRow leaderBefore = i == 0 ? null : leader(bids, i);
            BidRow leader = leader(bids, i + 1);
            String name = "bid " + bid.seq;

            report.same(name + " seq", previous == null ? 1 : previous.seq + 1, bid.seq);
            report.check(requests.add(bid.bidderId + "/" + bid.requestId), name + " counts a request twice");
            report.check(isHighEnough(lot, bid, leaderBefore, price), name + " was too low to be accepted");
            checkTime(report, name, lot, bid, previous);

            // The price only goes up, so it is the highest price that any bid so far called for.
            boolean ownRaise = leaderBefore != null && leaderBefore.bidderId == bid.bidderId;
            price = Math.max(price, priceCalledFor(lot, bids, i + 1, leader, ownRaise));
            report.same(name + " leader", leader.bidderId, bid.leaderAfter);
            report.same(name + " price", price, bid.priceAfter);
            report.check(bid.priceAfter <= leader.maxCents, name + " has a price above the leader's maximum");
            report.check(previous == null || bid.priceAfter >= previous.priceAfter, name + " made the price fall");
        }
    }

    /** The highest maximum leads, and the earliest one wins a tie. */
    private static BidRow leader(List<BidRow> bids, int count) {
        BidRow leader = bids.get(0);
        for (BidRow bid : bids.subList(1, count)) {
            if (bid.maxCents > leader.maxCents) {
                leader = bid;
            }
        }
        return leader;
    }

    private static boolean isHighEnough(LotRow lot, BidRow bid, BidRow leaderBefore, long priceBefore) {
        if (leaderBefore == null) {
            return bid.maxCents >= lot.startingPriceCents;
        }
        if (leaderBefore.bidderId == bid.bidderId) {
            return bid.maxCents > leaderBefore.maxCents;
        }
        return bid.maxCents >= priceBefore + step(priceBefore);
    }

    /**
     * One step above the best rival, but never above the leader's own maximum. A leader who raises their
     * own maximum does not bid against anyone, so only the reserve can move the price then.
     * The reserve counts only once the leader's maximum covers it.
     */
    private static long priceCalledFor(LotRow lot, List<BidRow> bids, int count, BidRow leader, boolean ownRaise) {
        long price = lot.startingPriceCents;
        if (leader.maxCents >= lot.reserveCents) {
            price = Math.max(price, lot.reserveCents);
        }
        if (ownRaise) {
            return price;
        }
        long rivalMax = 0;
        for (BidRow bid : bids.subList(0, count)) {
            if (bid.bidderId != leader.bidderId) {
                rivalMax = Math.max(rivalMax, bid.maxCents);
            }
        }
        if (rivalMax == 0) {
            return price;
        }
        return Math.max(price, Math.min(leader.maxCents, rivalMax + step(rivalMax)));
    }

    private static long step(long priceCents) {
        int band = 0;
        while (band < PRICE_BANDS.length && priceCents >= PRICE_BANDS[band]) {
            band++;
        }
        return STEPS[band];
    }

    private static void checkTime(Report report, String name, LotRow lot, BidRow bid, BidRow previous) {
        report.check(!bid.placedAt.isBefore(lot.startsAt), name + " came before the start");
        Instant earliestEnd = bid.placedAt.plus(lot.extension);
        if (previous == null) {
            report.check(bid.placedAt.isBefore(bid.endsAfter), name + " came at or after the end");
            report.check(!bid.endsAfter.isBefore(earliestEnd), name + " did not extend the end");
            return;
        }
        report.check(bid.placedAt.isBefore(previous.endsAfter), name + " came at or after the end");
        Instant expectedEnd = previous.endsAfter.isBefore(earliestEnd) ? earliestEnd : previous.endsAfter;
        report.same(name + " end", expectedEnd, bid.endsAfter);
    }

    /** One BID event for each bid, then at most one CLOSED event. */
    private static void checkEvents(Report report, List<BidRow> bids, List<LotEvent> events) {
        int bidEvents = 0;
        for (LotEvent event : events) {
            String name = "event " + event.seq();
            if (event.type().equals("CLOSED")) {
                report.check(event == events.get(events.size() - 1), name + " closed the lot but is not the last");
                continue;
            }
            bidEvents++;
            if (bidEvents > bids.size()) {
                report.check(false, name + " has no bid");
                continue;
            }
            BidRow bid = bids.get(bidEvents - 1);
            LotEvent expected = new LotEvent(event.lotId(), bid.seq, "BID", bid.placedAt, bid.priceAfter,
                    bid.leaderAfter, bidEvents, bid.endsAfter, "OPEN");
            report.same(name, expected, event);
        }
        report.check(bidEvents >= bids.size(), "there are " + bids.size() + " bids but " + bidEvents + " BID events");
    }

    private static void checkLotRow(Report report, LotRow lot, List<BidRow> bids, List<LotEvent> events) {
        BidRow last = bids.isEmpty() ? null : bids.get(bids.size() - 1);
        BidRow leader = bids.isEmpty() ? null : leader(bids, bids.size());
        Long price = last == null ? null : last.priceAfter;
        Long leaderId = leader == null ? null : leader.bidderId;

        report.same("lot price", price, lot.priceCents);
        report.same("lot leader", leaderId, lot.leaderId);
        // The maximum is secret, so this message must not show it.
        report.check(Objects.equals(leader == null ? null : leader.maxCents, lot.leaderMaxCents),
                "lot leader maximum does not match the bids");
        report.same("lot bid count", bids.size(), lot.bidCount);
        report.check(last == null || last.endsAfter.equals(lot.endsAt), "lot end does not match the last bid");

        LotEvent closed = events.stream().filter(event -> event.type().equals("CLOSED")).findFirst().orElse(null);
        long lastBidSeq = last == null ? 0 : last.seq;
        if (closed == null) {
            report.same("lot status", "OPEN", lot.status);
            report.same("lot last seq", lastBidSeq, lot.lastSeq);
            return;
        }
        String result = price != null && price >= lot.reserveCents ? "SOLD" : "UNSOLD";
        report.same("lot status", result, lot.status);
        report.same("lot last seq", lastBidSeq + 1, lot.lastSeq);
        report.check(!closed.at().isBefore(lot.endsAt), "lot closed before its end");
        report.same("closed event", new LotEvent(closed.lotId(), lastBidSeq + 1, "CLOSED", closed.at(), price,
                leaderId, bids.size(), lot.endsAt, result), closed);
    }

    private static LotRow readLot(Connection connection, long lotId) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("SELECT * FROM lot WHERE id = ?")) {
            select.setLong(1, lotId);
            try (ResultSet row = select.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                return new LotRow(row.getLong("starting_price_cents"), row.getLong("reserve_price_cents"),
                        SqlTime.read(row, "starts_at"), SqlTime.read(row, "ends_at"),
                        Duration.ofSeconds(row.getInt("extension_seconds")), row.getString("status"),
                        row.getObject("price_cents", Long.class), row.getObject("leader_id", Long.class),
                        row.getObject("leader_max_cents", Long.class), row.getInt("bid_count"),
                        row.getLong("last_seq"));
            }
        }
    }

    private static List<BidRow> readBids(Connection connection, long lotId) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT * FROM bid WHERE lot_id = ? ORDER BY seq, id")) {
            select.setLong(1, lotId);
            try (ResultSet row = select.executeQuery()) {
                List<BidRow> bids = new ArrayList<>();
                while (row.next()) {
                    bids.add(new BidRow(row.getLong("bidder_id"), row.getObject("request_id", UUID.class),
                            row.getLong("max_cents"), row.getLong("seq"), SqlTime.read(row, "placed_at"),
                            row.getLong("price_after"), row.getLong("leader_after"),
                            SqlTime.read(row, "ends_after")));
                }
                return bids;
            }
        }
    }

    private record LotRow(long startingPriceCents, long reserveCents, Instant startsAt, Instant endsAt,
                          Duration extension, String status, Long priceCents, Long leaderId,
                          Long leaderMaxCents, int bidCount, long lastSeq) {
    }

    private record BidRow(long bidderId, UUID requestId, long maxCents, long seq, Instant placedAt,
                          long priceAfter, long leaderAfter, Instant endsAfter) {
    }

    private static final class Report {
        private final List<String> problems = new ArrayList<>();

        void check(boolean ok, String problem) {
            if (!ok) {
                problems.add(problem);
            }
        }

        void same(String what, Object expected, Object actual) {
            check(Objects.equals(expected, actual), what + " is " + actual + " but should be " + expected);
        }
    }
}
