package dev.liveauction.app.lots;

import dev.liveauction.app.web.ApiException;
import dev.liveauction.engine.BidRules;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and creates lots. Only the engine changes a lot after that. */
@Repository
public class Lots {

    private static final Duration LONGEST_AUCTION = Duration.ofDays(90);
    private static final int MY_BIDS_LIMIT = 100;

    /** The leader's number is the count of bidders who came no later than the leader's first bid. */
    private static final String PUBLIC_COLUMNS = """
            l.id, l.title, l.description, l.model_year, l.odometer_miles, l.damage,
            l.starting_price_cents, l.price_cents, l.bid_count, l.starts_at, l.ends_at, l.status, l.last_seq,
            coalesce(l.price_cents, 0) >= l.reserve_price_cents AS reserve_met,
            CASE WHEN l.leader_id IS NOT NULL THEN (
                SELECT count(DISTINCT b.bidder_id) FROM bid b
                WHERE b.lot_id = l.id AND b.seq <= (
                    SELECT min(f.seq) FROM bid f WHERE f.lot_id = l.id AND f.bidder_id = l.leader_id)
            ) END AS leader_number
            """;

    private static final String SELECT_MY_BIDS = "SELECT " + PUBLIC_COLUMNS + """
            , mine.max_cents AS my_max_cents, l.leader_id = :bidder AS leading
            FROM lot l
            JOIN (SELECT lot_id, max(max_cents) AS max_cents
                  FROM bid WHERE bidder_id = :bidder GROUP BY lot_id) mine ON mine.lot_id = l.id
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    Lots(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Lot get(long id) {
        return jdbc.sql("SELECT " + PUBLIC_COLUMNS + " FROM lot l WHERE l.id = :id")
                .param("id", id)
                .query((row, n) -> readLot(row))
                .optional()
                .orElseThrow(Lots::notFound);
    }

    /** Open lots: the next one to end first. Closed lots: the last one to end first. */
    LotPage page(boolean open, int page, int size) {
        String where = open ? " WHERE l.status = 'OPEN' " : " WHERE l.status <> 'OPEN' ";
        String order = open ? " ORDER BY l.ends_at, l.id " : " ORDER BY l.ends_at DESC, l.id DESC ";
        List<Lot> items = jdbc.sql("SELECT " + PUBLIC_COLUMNS + " FROM lot l" + where + order
                        + "LIMIT :size OFFSET :offset")
                .param("size", size)
                .param("offset", (long) page * size)
                .query((row, n) -> readLot(row))
                .list();
        long total = jdbc.sql("SELECT count(*) FROM lot l" + where).query(Long.class).single();
        return new LotPage(items, total);
    }

    /** Lots this bidder has bid on: open ones first, then the ones that ended last. At most 100. */
    List<MyBid> bidsOf(long bidderId) {
        return jdbc.sql(SELECT_MY_BIDS + """
                        ORDER BY l.status = 'OPEN' DESC, CASE WHEN l.status = 'OPEN' THEN l.ends_at END, l.ends_at DESC
                        LIMIT :limit
                        """)
                .param("bidder", bidderId)
                .param("limit", MY_BIDS_LIMIT)
                .query((row, n) -> readMyBid(row))
                .list();
    }

    /** The same for one lot, however long ago it was. */
    MyBid bidOf(long bidderId, long lotId) {
        return jdbc.sql(SELECT_MY_BIDS + "WHERE l.id = :lot")
                .param("bidder", bidderId)
                .param("lot", lotId)
                .query((row, n) -> readMyBid(row))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_BID", "You have not bid on this lot."));
    }

    /** A start time in the past, or none, means now. */
    public Lot create(NewLot lot) {
        Instant now = clock.instant();
        Instant startsAt = lot.startsAt() == null || lot.startsAt().isBefore(now) ? now : lot.startsAt();
        if (!lot.endsAt().isAfter(startsAt)) {
            throw invalid("endsAt must be in the future and after startsAt");
        }
        if (lot.endsAt().isAfter(now.plus(LONGEST_AUCTION))) {
            throw invalid("endsAt must be at most " + LONGEST_AUCTION.toDays() + " days from now");
        }
        long id = jdbc.sql("""
                        INSERT INTO lot (title, description, model_year, odometer_miles, damage, starting_price_cents,
                                         reserve_price_cents, starts_at, ends_at, extension_seconds)
                        VALUES (:title, :description, :modelYear, :odometerMiles, :damage, :startingPrice,
                                :reservePrice, :startsAt, :endsAt, :extension)
                        RETURNING id
                        """)
                .param("title", lot.title().strip())
                .param("description", Objects.requireNonNullElse(lot.description(), ""))
                .param("modelYear", lot.modelYear())
                .param("odometerMiles", lot.odometerMiles())
                .param("damage", Objects.requireNonNullElse(lot.damage(), "None reported"))
                .param("startingPrice", lot.startingPriceCents())
                .param("reservePrice", Objects.requireNonNullElse(lot.reservePriceCents(), 0L))
                .param("startsAt", startsAt.atOffset(ZoneOffset.UTC))
                .param("endsAt", lot.endsAt().atOffset(ZoneOffset.UTC))
                .param("extension", Objects.requireNonNullElse(lot.extensionSeconds(), 30))
                .query(Long.class)
                .single();
        return get(id);
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LOT_NOT_FOUND", "There is no lot with this id.");
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }

    private MyBid readMyBid(ResultSet row) throws SQLException {
        boolean leading = row.getBoolean("leading");
        boolean won = leading && row.getString("status").equals("SOLD");
        return new MyBid(readLot(row), row.getLong("my_max_cents"), leading, won);
    }

    private Lot readLot(ResultSet row) throws SQLException {
        long startingPrice = row.getLong("starting_price_cents");
        Long price = row.getObject("price_cents", Long.class);
        String leader = price == null ? null : Alias.of(row.getInt("leader_number"));
        return new Lot(
                row.getLong("id"),
                row.getString("title"),
                row.getString("description"),
                row.getInt("model_year"),
                row.getInt("odometer_miles"),
                row.getString("damage"),
                startingPrice,
                price,
                BidRules.minimumBid(startingPrice, price),
                row.getInt("bid_count"),
                leader,
                row.getBoolean("reserve_met"),
                instant(row, "starts_at"),
                instant(row, "ends_at"),
                clock.instant(),
                row.getString("status"),
                row.getLong("last_seq"));
    }

    /** The driver reads timestamptz as OffsetDateTime but not as Instant. */
    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }
}
