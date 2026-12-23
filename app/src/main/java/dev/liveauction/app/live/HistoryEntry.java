package dev.liveauction.app.live;

import java.time.Instant;

record HistoryEntry(long seq, String type, Instant at, Long priceCents, String bidder, Instant endsAt) {

    static HistoryEntry of(LotUpdate update) {
        return new HistoryEntry(update.seq(), update.type(), update.at(), update.priceCents(), update.bidder(),
                update.endsAt());
    }
}
