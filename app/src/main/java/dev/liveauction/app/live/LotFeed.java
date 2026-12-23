package dev.liveauction.app.live;

import dev.liveauction.app.lots.Alias;
import dev.liveauction.engine.BidRules;
import dev.liveauction.engine.LotEvent;
import dev.liveauction.engine.LotEvents;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads lot events from the database and replaces bidder ids with public aliases. */
@Component
class LotFeed {

    private final LotEvents events;
    private final JdbcClient jdbc;

    LotFeed(LotEvents events, JdbcClient jdbc) {
        this.events = events;
        this.jdbc = jdbc;
    }

    /** Updates after {@code seq}, oldest first. */
    List<LotUpdate> after(long lotId, long seq, int limit) {
        List<LotEvent> found = events.after(lotId, seq, limit);
        if (found.isEmpty()) {
            return List.of();
        }
        long startingPrice = jdbc.sql("SELECT starting_price_cents FROM lot WHERE id = :lot")
                .param("lot", lotId)
                .query(Long.class)
                .single();
        // Read after the events, so every leader in them is already in this list.
        List<Long> bidders = jdbc.sql("SELECT bidder_id FROM bid WHERE lot_id = :lot GROUP BY bidder_id ORDER BY min(seq)")
                .param("lot", lotId)
                .query(Long.class)
                .list();
        return found.stream().map(event -> publicView(event, startingPrice, bidders)).toList();
    }

    private static LotUpdate publicView(LotEvent event, long startingPrice, List<Long> bidders) {
        String leader = event.leaderId() == null ? null : Alias.of(bidders.indexOf(event.leaderId()) + 1);
        return new LotUpdate(event.seq(), event.type(), event.at(), event.priceCents(), leader, event.bidCount(),
                event.endsAt(), event.status(), BidRules.minimumBid(startingPrice, event.priceCents()));
    }
}
