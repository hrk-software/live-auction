package dev.liveauction.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.postgresql.ds.PGPoolingDataSource;

/** A connection pool on a new, private PostgreSQL schema. Closing it drops the schema. */
// The driver's own pool is deprecated in favour of outside pools, but it is enough here.
@SuppressWarnings("deprecation")
public final class TestDatabase implements AutoCloseable {

    /** Enough for the 64 bidder test, and below PostgreSQL's default limit of 100. */
    private static final int TEST_CONNECTIONS = 70;

    private final String schema = "auction_" + UUID.randomUUID().toString().replace("-", "");
    private final PGPoolingDataSource pool;

    /** The database for tests. Fails if it cannot be reached: a skipped test would look like a passed one. */
    static TestDatabase forTests() {
        String url = env("TEST_DATABASE_URL", "jdbc:postgresql://localhost:5432/live_auction_test");
        String user = env("TEST_DATABASE_USER", "postgres");
        String password = env("TEST_DATABASE_PASSWORD", "postgres");
        try {
            return new TestDatabase(url, user, password, TEST_CONNECTIONS);
        } catch (SQLException e) {
            throw new IllegalStateException("These tests need PostgreSQL, and " + url + " did not work ("
                    + e.getMessage() + "). Start it, or set TEST_DATABASE_URL, TEST_DATABASE_USER and "
                    + "TEST_DATABASE_PASSWORD.", e);
        }
    }

    public TestDatabase(String url, String user, String password, int connections) throws SQLException {
        pool = new PGPoolingDataSource();
        pool.setDataSourceName(schema);
        pool.setUrl(url);
        pool.setUser(user);
        pool.setPassword(password);
        pool.setCurrentSchema(schema);
        pool.setMaxConnections(connections);
        execute("CREATE SCHEMA " + schema);
        execute(schemaSql());
    }

    public DataSource dataSource() {
        return pool;
    }

    /** Opens every connection now, so a benchmark does not measure logging in. */
    public void openAllConnections() throws SQLException {
        List<Connection> open = new ArrayList<>();
        for (int i = 0; i < pool.getMaxConnections(); i++) {
            open.add(pool.getConnection());
        }
        for (Connection connection : open) {
            connection.close();
        }
    }

    public void execute(String sql) throws SQLException {
        try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    public long number(String sql) throws SQLException {
        try (Connection connection = pool.getConnection();
             Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery(sql)) {
            row.next();
            return row.getLong(1);
        }
    }

    public List<Long> newBidders(int count) {
        return IntStream.range(0, count).mapToObj(i -> newBidder()).toList();
    }

    public long newBidder() {
        return insert("""
                INSERT INTO bidder (name, token_hash, created_at)
                VALUES ('Test bidder', uuid_send(gen_random_uuid()), now())
                RETURNING id
                """);
    }

    public long newLot(long startingPriceCents, long reserveCents, Instant startsAt, Instant endsAt,
                       int extensionSeconds) {
        return insert("""
                INSERT INTO lot (title, model_year, odometer_miles, starting_price_cents, reserve_price_cents,
                                 starts_at, ends_at, extension_seconds)
                VALUES ('Test car', 2020, 40000, ?, ?, ?, ?, ?)
                RETURNING id
                """, startingPriceCents, reserveCents, SqlTime.toSql(startsAt), SqlTime.toSql(endsAt),
                extensionSeconds);
    }

    private long insert(String sql, Object... values) {
        try (Connection connection = pool.getConnection();
             PreparedStatement insert = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                insert.setObject(i + 1, values[i]);
            }
            try (ResultSet row = insert.executeQuery()) {
                row.next();
                return row.getLong(1);
            }
        } catch (SQLException e) {
            throw new EngineException(e);
        }
    }

    @Override
    public void close() throws SQLException {
        execute("DROP SCHEMA " + schema + " CASCADE");
        pool.close();
    }

    private static String schemaSql() {
        try (InputStream file = BiddingEngine.class.getResourceAsStream("/schema.sql")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read schema.sql", e);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
