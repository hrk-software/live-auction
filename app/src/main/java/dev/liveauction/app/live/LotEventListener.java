package dev.liveauction.app.live;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.stream.Stream;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Waits for PostgreSQL to say that a lot changed, whichever app instance changed it, and tells the hub.
 *
 * <p>It has its own connection because LISTEN belongs to one connection for as long as it is open.
 * A notification carries only the lot id. The events come from the table, by number, so a lost
 * notification or a lost connection only delays them.
 *
 * <p>A SmartLifecycle stops before the web server does, which is what ending the open streams needs.
 */
@Component
class LotEventListener implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(LotEventListener.class);
    private static final int WAIT_MILLIS = 1000;
    private static final int RECONNECT_MILLIS = 1000;

    private final JdbcConnectionDetails database;
    private final StreamHub hub;
    private volatile boolean running;
    private Thread thread;

    LotEventListener(JdbcConnectionDetails database, StreamHub hub) {
        this.database = database;
        this.hub = hub;
    }

    @Override
    public void start() {
        running = true;
        hub.open();
        thread = Thread.ofPlatform().name("lot-event-listener").daemon().start(this::run);
    }

    @Override
    public void stop() {
        running = false;
        hub.close();
        try {
            thread.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void run() {
        while (running) {
            try (Connection connection = DriverManager.getConnection(
                    database.getJdbcUrl(), database.getUsername(), database.getPassword())) {
                listen(connection);
            } catch (SQLException | RuntimeException e) {
                log.warn("Lost the notification connection, trying again: {}", e.toString());
                pause();
            }
        }
    }

    private void listen(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET application_name = 'live-auction-listener'"); // easy to find in pg_stat_activity
            statement.execute("LISTEN lot_events");
        }
        hub.pushAll();
        PGConnection postgres = connection.unwrap(PGConnection.class);
        while (running) {
            PGNotification[] notifications = postgres.getNotifications(WAIT_MILLIS);
            if (notifications == null || notifications.length == 0) {
                // A connection that died silently looks just like a quiet one, so ask.
                if (!connection.isValid(5)) {
                    throw new SQLException("The connection is no longer valid");
                }
                continue;
            }
            // Many bids at once on one lot need only one read.
            Stream.of(notifications).map(PGNotification::getParameter).distinct()
                    .map(Long::valueOf).forEach(hub::push);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(RECONNECT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
