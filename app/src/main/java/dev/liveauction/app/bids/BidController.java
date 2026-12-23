package dev.liveauction.app.bids;

import dev.liveauction.app.auth.Bidder;
import dev.liveauction.app.lots.Lots;
import dev.liveauction.app.web.ApiException;
import dev.liveauction.app.web.RateLimiter;
import dev.liveauction.engine.BidResult;
import dev.liveauction.engine.BiddingEngine;
import dev.liveauction.engine.PlaceBid;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BidController {

    private final BiddingEngine engine;
    private final RateLimiter rateLimiter;

    BidController(BiddingEngine engine, @Qualifier("bidRateLimiter") RateLimiter rateLimiter) {
        this.engine = engine;
        this.rateLimiter = rateLimiter;
    }

    /** 201 for a new bid, 200 when the same request was already counted earlier. */
    @PostMapping("/api/lots/{lotId}/bids")
    ResponseEntity<BidResponse> place(Bidder bidder,
                                      @PathVariable long lotId,
                                      @RequestHeader("Idempotency-Key") UUID requestId,
                                      @Valid @RequestBody BidRequest request) {
        rateLimiter.take(bidder.id());
        BidResult result = engine.place(new PlaceBid(lotId, bidder.id(), request.maxCents(), requestId));
        return switch (result) {
            case BidResult.Accepted bid -> ResponseEntity
                    .status(bid.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                    .body(new BidResponse(bid.seq(), bid.priceCents(), bid.leading(), bid.endsAt(), bid.replayed()));
            case BidResult.Rejected rejected -> throw refusal(rejected);
        };
    }

    private static ApiException refusal(BidResult.Rejected rejected) {
        String code = rejected.reason().name();
        return switch (rejected.reason()) {
            case LOT_NOT_FOUND -> Lots.notFound();
            case REQUEST_ID_REUSED -> new ApiException(HttpStatus.CONFLICT, code,
                    "This Idempotency-Key was already used for a different bid.");
            case NOT_STARTED -> new ApiException(HttpStatus.CONFLICT, code, "Bidding has not started yet.");
            case CLOSED -> new ApiException(HttpStatus.CONFLICT, code, "Bidding on this lot has ended.");
            case TOO_LOW -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code,
                    "The bid is below the minimum.").with("minimumCents", rejected.minimumCents());
            case INVALID_AMOUNT -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code,
                    "The amount must be above zero and at most 100 million dollars.");
        };
    }
}
