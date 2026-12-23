package dev.liveauction.engine;

import java.util.UUID;

/**
 * One request to bid. {@code maxCents} is the most the bidder would pay, not the price they will pay.
 * The client picks {@code requestId} and sends the same one again when it retries.
 */
public record PlaceBid(long lotId, long bidderId, long maxCents, UUID requestId) {

    /** Leaves out the maximum, because it is secret and this text can end up in a log. */
    @Override
    public String toString() {
        return "PlaceBid[lotId=" + lotId + ", bidderId=" + bidderId + ", requestId=" + requestId + "]";
    }
}
