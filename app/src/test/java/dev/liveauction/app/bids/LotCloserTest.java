package dev.liveauction.app.bids;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.liveauction.engine.BiddingEngine;
import org.junit.jupiter.api.Test;

class LotCloserTest {

    private final BiddingEngine engine = mock(BiddingEngine.class);

    @Test
    void keepsGoingUntilABatchIsNotFull() {
        when(engine.closeDue(LotCloser.BATCH)).thenReturn(LotCloser.BATCH, LotCloser.BATCH, 3);

        new LotCloser(engine).closeDueLots();

        verify(engine, times(3)).closeDue(LotCloser.BATCH);
    }
}
