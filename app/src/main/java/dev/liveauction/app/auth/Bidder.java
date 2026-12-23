package dev.liveauction.app.auth;

import dev.liveauction.app.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The bidder who sent the request. A controller method that has this as a parameter needs a valid
 * token: {@link BidderArgumentResolver} is the only thing that creates one from a request.
 */
public record Bidder(long id, String name, boolean admin) {

    public void requireAdmin() {
        if (!admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only an administrator can do this.");
        }
    }
}
