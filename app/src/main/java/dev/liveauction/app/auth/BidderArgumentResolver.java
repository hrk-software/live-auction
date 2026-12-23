package dev.liveauction.app.auth;

import dev.liveauction.app.web.ApiException;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Turns {@code Authorization: Bearer <token>} into a {@link Bidder}, or answers 401.
 *
 * <p>Why not Spring Security: this API has random tokens, two roles and no cookies, sessions or
 * passwords. This class is all it needs, and a controller cannot forget the check, because without
 * the parameter it does not know who is asking. With logins or OAuth, Spring Security would be right.
 */
@Component
class BidderArgumentResolver implements HandlerMethodArgumentResolver {

    private static final String PREFIX = "Bearer ";

    private final Bidders bidders;

    BidderArgumentResolver(Bidders bidders) {
        this.bidders = bidders;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == Bidder.class;
    }

    @Override
    public Bidder resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            throw unauthorized();
        }
        String token = header.substring(PREFIX.length()).trim();
        return bidders.findByToken(token).orElseThrow(BidderArgumentResolver::unauthorized);
    }

    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "A valid bearer token is required.")
                .withHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    }
}
