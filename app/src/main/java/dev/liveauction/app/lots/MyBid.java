package dev.liveauction.app.lots;

/** A lot the bidder has bid on, with their own maximum. Only ever sent to that bidder. */
public record MyBid(Lot lot, long yourMaxCents, boolean leading, boolean won) {
}
