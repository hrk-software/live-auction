package dev.liveauction.app;

import dev.liveauction.engine.BiddingEngine;
import dev.liveauction.engine.LotEvents;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The engine is plain Java, so this is the only place that connects it to Spring. */
@Configuration
class EngineConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    BiddingEngine biddingEngine(DataSource dataSource, Clock clock) {
        return new BiddingEngine(dataSource, clock);
    }

    @Bean
    LotEvents lotEvents(DataSource dataSource) {
        return new LotEvents(dataSource);
    }
}
