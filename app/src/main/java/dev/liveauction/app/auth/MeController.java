package dev.liveauction.app.auth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

    @GetMapping("/api/me")
    Bidder me(Bidder bidder) {
        return bidder;
    }
}
