package dev.liveauction.app.demo;

import dev.liveauction.app.lots.Lots;
import dev.liveauction.app.lots.NewLot;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Opens the twelve demo lots, and opens a new round when the last one has closed. */
@Component
@Profile("demo")
class DemoLots {

    /** Any fixed number works, as long as every app instance uses the same one. */
    private static final long LOCK_ID = 41_212;

    private final JdbcClient jdbc;
    private final Lots lots;
    private final Clock clock;
    private final TransactionTemplate transactions;

    DemoLots(JdbcClient jdbc, Lots lots, Clock clock, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.lots = lots;
        this.clock = clock;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelay = 5000)
    void openNewRoundIfNeeded() {
        transactions.executeWithoutResult(status -> openNewRound());
    }

    /** The database lock lasts until the end of the transaction, so two app instances cannot both open a round. */
    private void openNewRound() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:id)").param("id", LOCK_ID).query((row, n) -> true).single();
        long openLots = jdbc.sql("SELECT count(*) FROM lot WHERE status = 'OPEN'").query(Long.class).single();
        if (openLots > 0) {
            return;
        }
        deleteOldRounds();
        Instant now = clock.instant();
        for (DemoVehicle vehicle : DemoVehicle.ALL) {
            lots.create(new NewLot(
                    vehicle.year() + " " + vehicle.name(),
                    "Simulated listing. " + vehicle.description(),
                    vehicle.year(),
                    vehicle.miles(),
                    vehicle.damage(),
                    vehicle.startingDollars() * 100,
                    vehicle.reserveDollars() * 100,
                    now,
                    now.plus(Duration.ofMinutes(vehicle.minutes())),
                    30));
        }
    }

    /** Keeps the demo database small. Real bids are never deleted: this class exists only in the demo. */
    private void deleteOldRounds() {
        Instant limit = clock.instant().minus(Duration.ofDays(1));
        for (String table : new String[] {"lot_event", "bid"}) {
            jdbc.sql("DELETE FROM " + table + " WHERE lot_id IN (SELECT id FROM lot WHERE ends_at < :limit)")
                    .param("limit", limit.atOffset(ZoneOffset.UTC))
                    .update();
        }
        jdbc.sql("DELETE FROM lot WHERE ends_at < :limit")
                .param("limit", limit.atOffset(ZoneOffset.UTC))
                .update();
    }
}
