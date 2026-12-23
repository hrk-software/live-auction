package dev.liveauction.app.lots;

import java.time.Instant;

/**
 * A lot as everyone may see it. It has no field for the reserve price or for anyone's maximum,
 * so those cannot end up in an answer by accident. The price itself does show the reserve once it is met,
 * because the system then bids exactly up to it.
 */
public record Lot(
        long id,
        String title,
        String description,
        int modelYear,
        int odometerMiles,
        String damage,
        long startingPriceCents,
        Long priceCents,
        long minimumBidCents,
        int bidCount,
        String leader,
        boolean reserveMet,
        Instant startsAt,
        Instant endsAt,
        Instant serverTime,
        String status,
        long lastSeq) {
}
