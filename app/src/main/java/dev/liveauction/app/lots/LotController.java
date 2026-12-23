package dev.liveauction.app.lots;

import dev.liveauction.app.auth.Bidder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LotController {

    /** Values of ?status=. Lower case because that is what the URL uses. */
    enum StatusFilter { open, closed }

    private final Lots lots;

    LotController(Lots lots) {
        this.lots = lots;
    }

    @GetMapping("/api/lots")
    LotPage list(@RequestParam(defaultValue = "open") StatusFilter status,
                 @RequestParam(defaultValue = "0") @Min(0) int page,
                 @RequestParam(defaultValue = "24") @Min(1) @Max(100) int size) {
        return lots.page(status == StatusFilter.open, page, size);
    }

    @GetMapping("/api/lots/{id}")
    Lot get(@PathVariable long id) {
        return lots.get(id);
    }

    /** Spring fills the parameters in order, so a request without a token is refused before its body is read. */
    @PostMapping("/api/lots")
    ResponseEntity<Lot> create(Bidder bidder, @Valid @RequestBody NewLot newLot) {
        bidder.requireAdmin();
        Lot lot = lots.create(newLot);
        return ResponseEntity.created(URI.create("/api/lots/" + lot.id())).body(lot);
    }

    @GetMapping("/api/me/bids")
    List<MyBid> myBids(Bidder bidder) {
        return lots.bidsOf(bidder.id());
    }

    @GetMapping("/api/lots/{id}/my-bid")
    MyBid myBid(Bidder bidder, @PathVariable long id) {
        return lots.bidOf(bidder.id(), id);
    }
}
