package dev.liveauction.engine;

import java.time.Duration;
import java.time.Instant;

/** The bidding rules as pure functions: no database, no clock. */
public final class BidRules {

    /** 100 million dollars. */
    public static final long MAX_BID_CENTS = 100_000_000_00L;

    /** Who is winning, the most they would pay (secret), and what they pay right now. */
    public record Lead(long bidderId, long maxCents, long priceCents) {
    }

    private BidRules() {
    }

    public static boolean isValidAmount(long maxCents) {
        return maxCents > 0 && maxCents <= MAX_BID_CENTS;
    }

    /** The smallest step up from a price. Expensive cars move in bigger steps. */
    public static long increment(long priceCents) {
        if (priceCents < 100_00) return 5_00;
        if (priceCents < 500_00) return 10_00;
        if (priceCents < 1_000_00) return 25_00;
        if (priceCents < 5_000_00) return 50_00;
        if (priceCents < 10_000_00) return 100_00;
        return 250_00;
    }

    /** The lowest bid that anyone except the leader can place. The price is null before the first bid. */
    public static long minimumBid(long startingPriceCents, Long priceCents) {
        return priceCents == null ? startingPriceCents : priceCents + increment(priceCents);
    }

    /** The lowest bid this bidder can place. {@code lead} is null before the first bid. */
    public static long minimumBidFor(long bidderId, Lead lead, long startingPriceCents) {
        if (lead == null) {
            return minimumBid(startingPriceCents, null);
        }
        if (lead.bidderId() == bidderId) {
            return lead.maxCents() + 1;
        }
        return minimumBid(startingPriceCents, lead.priceCents());
    }

    /**
     * The lead after an allowed bid. {@code lead} is null before the first bid.
     * The caller has already checked the bid against {@link #minimumBidFor}.
     */
    public static Lead next(Lead lead, long startingPriceCents, long reserveCents, long bidderId, long maxCents) {
        if (lead == null) {
            return withReserve(bidderId, maxCents, startingPriceCents, reserveCents);
        }
        if (lead.bidderId() == bidderId) {
            return withReserve(bidderId, maxCents, lead.priceCents(), reserveCents);
        }
        if (maxCents > lead.maxCents()) {
            long price = Math.min(maxCents, lead.maxCents() + increment(lead.maxCents()));
            return withReserve(bidderId, maxCents, price, reserveCents);
        }
        // The leader bids just enough to stay ahead. On a tie that is their whole maximum: earlier bid wins.
        long price = Math.min(lead.maxCents(), maxCents + increment(maxCents));
        return withReserve(lead.bidderId(), lead.maxCents(), price, reserveCents);
    }

    /**
     * If the leader's maximum covers the reserve, the system bids up to it for them. If not, the price
     * stays as it is: moving it to their maximum would tell everyone what that secret maximum is.
     */
    private static Lead withReserve(long bidderId, long maxCents, long priceCents, long reserveCents) {
        long price = maxCents >= reserveCents ? Math.max(priceCents, reserveCents) : priceCents;
        return new Lead(bidderId, maxCents, price);
    }

    /** A bid near the end gives everyone else a fair chance to answer. */
    public static Instant endAfterBid(Instant endsAt, Instant now, Duration extension) {
        boolean nearTheEnd = Duration.between(now, endsAt).compareTo(extension) < 0;
        return nearTheEnd ? now.plus(extension) : endsAt;
    }

    /** {@code lead} is null if nobody bid. */
    public static boolean isSold(Lead lead, long reserveCents) {
        return lead != null && lead.priceCents() >= reserveCents;
    }
}
