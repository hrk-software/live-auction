package dev.liveauction.app.bids;

import java.time.Instant;

record BidResponse(long seq, long priceCents, boolean leading, Instant endsAt, boolean replayed) {
}
