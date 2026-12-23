package dev.liveauction.app.bids;

import jakarta.validation.constraints.NotNull;

/** The most this bidder would pay. Not logged anywhere. */
record BidRequest(@NotNull Long maxCents) {

    @Override
    public String toString() {
        return "BidRequest[maxCents=secret]";
    }
}
