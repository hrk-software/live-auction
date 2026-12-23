package dev.liveauction.app.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Lets the administrator give someone a token to bid with. */
@RestController
class BidderController {

    record NewBidder(@NotBlank @Size(max = 60) String name) {
    }

    /** The only time the token is shown: the database keeps just its hash. */
    record CreatedBidder(long id, String name, String token) {
    }

    private final Bidders bidders;

    BidderController(Bidders bidders) {
        this.bidders = bidders;
    }

    @PostMapping("/api/bidders")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedBidder create(Bidder caller, @Valid @RequestBody NewBidder newBidder) {
        caller.requireAdmin();
        String name = newBidder.name().strip();
        String token = Tokens.random();
        return new CreatedBidder(bidders.create(name, token), name, token);
    }
}
