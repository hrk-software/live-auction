package dev.liveauction.app.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class StreamClientTest {

    private static final long LONG_TIME = 60_000;

    private final LotFeed feed = mock(LotFeed.class);
    private final RecordingEmitter emitter = new RecordingEmitter();
    private StreamClient client;

    @AfterEach
    void stopTheThread() {
        emitter.network.countDown();
        client.stop();
    }

    @Test
    void anEventThatIsInTheDatabaseAndInTheQueueIsSentOnce() {
        when(feed.after(anyLong(), anyLong(), anyInt())).thenReturn(List.of(update(1), update(2)));
        client = new StreamClient(7, 0, emitter, feed, LONG_TIME);
        client.offer(update(2));
        client.offer(update(3));

        emitter.network.countDown();
        Thread.ofVirtual().start(client);

        await().until(() -> emitter.ids().size() >= 3);
        client.stop();
        await().until(() -> emitter.completed);
        assertThat(emitter.ids()).containsExactly("1", "2", "3");
    }

    @Test
    void aQuietStreamGetsHeartbeats() {
        when(feed.after(anyLong(), anyLong(), anyInt())).thenReturn(List.of());
        client = new StreamClient(7, 0, emitter, feed, 20);
        emitter.network.countDown();
        Thread.ofVirtual().start(client);

        await().until(() -> emitter.sent.stream().filter(text -> text.startsWith(":heartbeat")).count() >= 2);
        assertThat(emitter.sent.getFirst()).startsWith(":connected");
    }

    @Test
    void aClientThatCannotKeepUpIsDisconnectedWithoutBlockingAnyone() {
        when(feed.after(anyLong(), anyLong(), anyInt())).thenReturn(List.of());
        client = new StreamClient(7, 0, emitter, feed, LONG_TIME);
        Thread.ofVirtual().start(client); // hangs in its first write

        // This runs on the test thread, so the test would hang here if offer waited.
        for (int seq = 1; seq <= StreamClient.QUEUE_SIZE + 10; seq++) {
            client.offer(update(seq));
        }
        assertThat(emitter.completed).isFalse();

        emitter.network.countDown();
        await().atMost(Duration.ofSeconds(5)).until(() -> emitter.completed);
        assertThat(emitter.ids()).isEmpty();
    }

    private static LotUpdate update(long seq) {
        Instant now = Instant.EPOCH;
        return new LotUpdate(seq, "BID", now, 1000L, "Bidder 1", 1, now, "OPEN", 1500);
    }

    /** Writes into a list. Every write waits until {@code network} is open. */
    private static final class RecordingEmitter extends SseEmitter {

        private final CountDownLatch network = new CountDownLatch(1);
        private final List<String> sent = new CopyOnWriteArrayList<>();
        private volatile boolean completed;

        @Override
        public void send(SseEventBuilder event) {
            try {
                network.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            sent.add(event.build().stream().map(part -> part.getData().toString()).collect(Collectors.joining()));
        }

        @Override
        public void complete() {
            completed = true;
        }

        private List<String> ids() {
            return sent.stream().filter(text -> text.startsWith("id:"))
                    .map(text -> text.substring(3, text.indexOf('\n'))).toList();
        }
    }
}
