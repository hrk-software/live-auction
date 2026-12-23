package dev.liveauction.app.lots;

import dev.liveauction.engine.BidRules;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Body of POST /api/lots. Fields without NotNull or NotBlank are optional. */
public record NewLot(
        @NotBlank @Size(max = 120) String title,
        @Size(max = 2000) String description,
        @NotNull @Min(1900) @Max(2100) Integer modelYear,
        @NotNull @Min(0) @Max(5_000_000) Integer odometerMiles,
        @Size(max = 200) String damage,
        @NotNull @Min(1) @Max(BidRules.MAX_BID_CENTS) Long startingPriceCents,
        @Min(0) @Max(BidRules.MAX_BID_CENTS) Long reservePriceCents,
        Instant startsAt,
        @NotNull Instant endsAt,
        @Min(0) @Max(600) Integer extensionSeconds) {
}
