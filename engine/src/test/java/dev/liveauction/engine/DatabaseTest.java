package dev.liveauction.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.liveauction.engine.BidResult.Accepted;
import dev.liveauction.engine.BidResult.Rejected;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;

/** Base for tests that use PostgreSQL. Each test class gets its own schema. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class DatabaseTest {

    static final Instant START = Instant.parse("2030-01-01T10:00:00Z");
    static final Instant END = Instant.parse("2030-01-01T11:00:00Z");

    TestDatabase database;
    LotAudit audit;

    @BeforeAll
    void openDatabase() {
        database = TestDatabase.forTests();
        audit = new LotAudit(database.dataSource());
    }

    @AfterAll
    void closeDatabase() throws SQLException {
        if (database != null) {
            database.close();
        }
    }

    static PlaceBid bid(long lotId, long bidderId, long maxCents) {
        return new PlaceBid(lotId, bidderId, maxCents, UUID.randomUUID());
    }

    static Accepted accepted(BidResult result) {
        assertThat(result).isInstanceOf(Accepted.class);
        return (Accepted) result;
    }

    static void assertRejected(BidResult result, Reason reason) {
        assertThat(result).isEqualTo(new Rejected(reason, null));
    }

    static void assertTooLow(BidResult result, long minimumCents) {
        assertThat(result).isEqualTo(new Rejected(Reason.TOO_LOW, minimumCents));
    }

    void assertCorrect(long lotId) {
        assertThat(audit.check(lotId)).as("broken truths on lot %d", lotId).isEmpty();
    }
}
