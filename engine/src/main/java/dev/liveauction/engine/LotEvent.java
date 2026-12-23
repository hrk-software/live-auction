package dev.liveauction.engine;

import java.time.Instant;

/** One public change to a lot. {@code priceCents} and {@code leaderId} are null if nobody has bid. */
public record LotEvent(long lotId, long seq, String type, Instant at, Long priceCents, Long leaderId,
                       int bidCount, Instant endsAt, String status) {
}
