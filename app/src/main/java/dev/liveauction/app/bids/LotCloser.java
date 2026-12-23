package dev.liveauction.app.bids;

import dev.liveauction.engine.BiddingEngine;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Marks lots as sold or unsold once their time is up. Runs in every app instance; the engine makes
 * sure they do not close the same lot twice. A late run is harmless: the engine refuses bids after
 * the end time even while the lot still says OPEN.
 */
@Component
class LotCloser {

    static final int BATCH = 50;

    private final BiddingEngine engine;

    LotCloser(BiddingEngine engine) {
        this.engine = engine;
    }

    @Scheduled(fixedDelay = 1000)
    void closeDueLots() {
        int closed;
        do {
            closed = engine.closeDue(BATCH);
        } while (closed == BATCH);
    }
}
