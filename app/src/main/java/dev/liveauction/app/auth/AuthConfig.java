package dev.liveauction.app.auth;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class AuthConfig implements WebMvcConfigurer {

    private final BidderArgumentResolver bidderArgumentResolver;

    AuthConfig(BidderArgumentResolver bidderArgumentResolver) {
        this.bidderArgumentResolver = bidderArgumentResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(bidderArgumentResolver);
    }
}
