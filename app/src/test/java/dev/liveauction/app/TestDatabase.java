package dev.liveauction.app;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** Empties the test database once, before the first app starts. */
final class TestDatabase {

    /** Second schema, so that the demo's own lots do not mix with those of the other tests. */
    static final String DEMO_SCHEMA = "demo_test";

    static {
        try (Connection connection = DriverManager.getConnection(
                setting("TEST_DATABASE_URL", "jdbc:postgresql://localhost:5432/live_auction_test"),
                setting("TEST_DATABASE_USER", "postgres"),
                setting("TEST_DATABASE_PASSWORD", "postgres"));
             Statement statement = connection.createStatement()) {
            if (!connection.getCatalog().endsWith("_test")) {
                throw new IllegalStateException("The name of the test database must end with _test");
            }
            statement.execute("DROP SCHEMA IF EXISTS " + DEMO_SCHEMA + " CASCADE");
            statement.execute("DROP SCHEMA IF EXISTS public CASCADE");
            statement.execute("CREATE SCHEMA public");
        } catch (SQLException e) {
            throw new IllegalStateException("The tests need a PostgreSQL database, see TEST_DATABASE_URL", e);
        }
    }

    private TestDatabase() {
    }

    /** Calling this runs the block above the first time and does nothing after that. */
    static void prepare() {
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }
}
