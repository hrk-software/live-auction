package dev.liveauction.app.demo;

import dev.liveauction.app.auth.Bidders;
import dev.liveauction.app.auth.Tokens;
import dev.liveauction.engine.BidRules;
import dev.liveauction.engine.BiddingEngine;
import dev.liveauction.engine.PlaceBid;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Bids on a random demo lot every few seconds so that a visitor sees prices move. The bids go
 * through the same engine as everyone else's and get no special treatment.
 */
@Component
@Profile("demo")
class SimulatedBidders implements ApplicationRunner {

    private static final int COUNT = 6;

    private record Target(long lotId, long minimumCents, Long leaderId) {
    }

    private final Bidders bidders;
    private final BiddingEngine engine;
    private final JdbcClient jdbc;
    private final Clock clock;
    private volatile List<Long> bidderIds = List.of();

    SimulatedBidders(Bidders bidders, BiddingEngine engine, JdbcClient jdbc, Clock clock) {
        this.bidders = bidders;
        this.engine = engine;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Their tokens are random and thrown away: nobody can sign in as a simulated bidder. */
    @Override
    public void run(ApplicationArguments args) {
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= COUNT; i++) {
            ids.add(bidders.create("Simulated bidder " + i, Tokens.random()));
        }
        bidderIds = List.copyOf(ids);
    }

    @Scheduled(fixedDelay = 3000)
    void bidOnce() {
        Target target = randomLotBelowBudget();
        if (target == null) {
            return;
        }
        List<Long> others = bidderIds.stream().filter(id -> !id.equals(target.leaderId())).toList();
        if (others.isEmpty()) {
            return; // the bidders are not created yet
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long bidderId = others.get(random.nextInt(others.size()));
        long max = target.minimumCents() + random.nextInt(4) * BidRules.increment(target.minimumCents());
        // The answer does not matter: a visitor may have bid first, and then this one is simply too low.
        engine.place(new PlaceBid(target.lotId(), bidderId, max, UUID.randomUUID()));
    }

    /** Prefers lots that end soon, and stops near the car's value so that a visitor can win. */
    private Target randomLotBelowBudget() {
        return jdbc.sql("""
                        SELECT id, starting_price_cents, price_cents, leader_id
                        FROM lot
                        WHERE status = 'OPEN'
                          AND coalesce(price_cents, 0) < greatest(reserve_price_cents * 5 / 4, starting_price_cents * 5)
                        ORDER BY random() * (ends_at - :now)
                        LIMIT 1
                        """)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .query((row, n) -> new Target(
                        row.getLong("id"),
                        BidRules.minimumBid(row.getLong("starting_price_cents"), row.getObject("price_cents", Long.class)),
                        row.getObject("leader_id", Long.class)))
                .optional()
                .orElse(null);
    }
}
