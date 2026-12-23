package dev.liveauction.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import dev.liveauction.app.web.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StreamHubTest {

    private final LotFeed feed = mock(LotFeed.class); // returns empty lists
    private final StreamHub hub = new StreamHub(feed, 3, 2);

    @AfterEach
    void close() {
        hub.close();
    }

    @Test
    void theNumberOfStreamsIsLimited() {
        hub.join(7, 0, 0, "a");
        hub.join(7, 0, 0, "b");
        hub.join(8, 0, 0, "c");
        assertRefused("d", 503);
    }

    @Test
    void oneAddressCannotTakeAllStreams() {
        hub.join(7, 0, 0, "a");
        hub.join(8, 0, 0, "a");
        for (int i = 0; i < 5; i++) {
            assertRefused("a", 429);
        }
        // The refused attempts took no place and the last one is still free for someone else.
        assertThat(hub.join(7, 0, 0, "b")).isNotNull();
    }

    @Test
    void aClosedStreamGivesItsPlaceBackAndItsAddressIsForgotten() {
        hub.join(7, 0, 0, "a");
        hub.join(7, 0, 0, "a");
        assertThat(hub.addresses()).isEqualTo(1);

        hub.close();
        await().until(() -> hub.watching(7) == 0 && hub.addresses() == 0);
        hub.open();
        assertThat(hub.join(7, 0, 0, "a")).isNotNull();
        assertThat(hub.join(7, 0, 0, "a")).isNotNull();
    }

    @Test
    void aLotThatNobodyWatchesIsNotRead() {
        hub.push(7);
        verifyNoInteractions(feed);
    }

    private void assertRefused(String address, int status) {
        assertThatThrownBy(() -> hub.join(7, 0, 0, address)).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.getStatusCode().value()).isEqualTo(status);
            assertThat(error.getBody().getProperties()).containsEntry("code", "TOO_MANY_STREAMS");
        });
    }
}
