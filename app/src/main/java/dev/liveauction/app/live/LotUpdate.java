package dev.liveauction.app.live;

import java.time.Instant;

/** One public change to a lot. {@code bidder} is the alias of whoever leads after it. */
public record LotUpdate(long seq, String type, Instant at, Long priceCents, String bidder, int bidCount,
                        Instant endsAt, String status, long minimumBidCents) {
}
