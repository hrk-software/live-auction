package dev.liveauction.engine;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/** Reads the public history of a lot, so a client that lost its connection can catch up. */
public final class LotEvents {

    private final DataSource dataSource;

    public LotEvents(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** Events with a higher number than {@code seq}, oldest first. */
    public List<LotEvent> after(long lotId, long seq, int limit) {
        return Transactions.run(dataSource, connection -> read(connection, lotId, seq, limit));
    }

    static List<LotEvent> read(Connection connection, long lotId, long seq, int limit) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT lot_id, seq, type, at, price_cents, leader_id, bid_count, ends_at, status
                FROM lot_event
                WHERE lot_id = ? AND seq > ?
                ORDER BY seq
                LIMIT ?
                """)) {
            select.setLong(1, lotId);
            select.setLong(2, seq);
            select.setInt(3, limit);
            try (ResultSet row = select.executeQuery()) {
                List<LotEvent> events = new ArrayList<>();
                while (row.next()) {
                    events.add(new LotEvent(row.getLong("lot_id"), row.getLong("seq"), row.getString("type"),
                            SqlTime.read(row, "at"), row.getObject("price_cents", Long.class),
                            row.getObject("leader_id", Long.class), row.getInt("bid_count"),
                            SqlTime.read(row, "ends_at"), row.getString("status")));
                }
                return events;
            }
        }
    }
}
