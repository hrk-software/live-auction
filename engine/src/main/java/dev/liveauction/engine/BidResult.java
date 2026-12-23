package dev.liveauction.engine;

import java.time.Instant;

public sealed interface BidResult {

    /**
     * The bid counts. When {@code replayed} is true this is the saved answer to an earlier request with
     * the same id, so {@code leading} says what was true back then and may no longer be true.
     */
    record Accepted(long lotId, long seq, long priceCents, boolean leading, Instant endsAt, boolean replayed)
            implements BidResult {
    }

    /** The bid does not count. {@code minimumCents} is set only for {@link Reason#TOO_LOW}. */
    record Rejected(Reason reason, Long minimumCents) implements BidResult {
    }
}
