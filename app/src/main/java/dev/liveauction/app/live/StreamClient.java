package dev.liveauction.app.live;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * One open event stream. It has its own virtual thread, so nobody waits in line behind a slow client.
 *
 * <p>That is not free on Java 21: while Tomcat waits to write to a stuck client, the virtual thread
 * keeps a carrier thread busy, for up to the 10 seconds after which the write fails. The JVM adds
 * spare carrier threads, but only up to a limit, so very many stuck clients could still delay other
 * streams. The limit on streams per address makes that harder to cause.
 *
 * <p>The hub starts filling the queue before this thread reads the missed events from the database.
 * An event can therefore arrive twice, but never get lost, and {@code lastSeq} drops the second copy.
 */
class StreamClient implements Runnable {

    static final int QUEUE_SIZE = 256;
    private static final int CATCH_UP_BATCH = 200;
    private static final Logger log = LoggerFactory.getLogger(StreamClient.class);

    /** Only wakes up a waiting thread. Its number is so low that it is never sent. */
    private static final LotUpdate WAKE_UP = new LotUpdate(-1, null, null, null, null, 0, null, null, 0);

    private final long lotId;
    private final SseEmitter emitter;
    private final LotFeed feed;
    private final long heartbeatMillis;
    private final BlockingQueue<LotUpdate> queue = new ArrayBlockingQueue<>(QUEUE_SIZE);

    private long lastSeq; // used only by this client's thread
    private volatile boolean stopped;

    StreamClient(long lotId, long lastSeq, SseEmitter emitter, LotFeed feed, long heartbeatMillis) {
        this.lotId = lotId;
        this.lastSeq = lastSeq;
        this.emitter = emitter;
        this.feed = feed;
        this.heartbeatMillis = heartbeatMillis;
    }

    /**
     * Never blocks. A client that is 256 events behind is disconnected: its browser connects again
     * with Last-Event-ID and gets the rest from the database.
     */
    void offer(LotUpdate update) {
        if (!queue.offer(update)) {
            stop();
        }
    }

    void stop() {
        stopped = true;
        queue.offer(WAKE_UP); // if the queue is full, the thread is not waiting on it
    }

    @Override
    public void run() {
        try {
            // Without this first write the browser would not see an open connection until the first event.
            emitter.send(SseEmitter.event().comment("connected"));
            catchUp();
            followLive();
            emitter.complete();
        } catch (IOException e) {
            // The client is gone. The servlet container cleans up the request after a failed write.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            emitter.complete();
        } catch (RuntimeException e) {
            // For example no database. Ending the stream makes the browser connect again and catch up.
            log.warn("Event stream for lot {} ended: {}", lotId, e.toString());
            emitter.complete();
        }
    }

    private void catchUp() throws IOException {
        List<LotUpdate> missed;
        do {
            missed = feed.after(lotId, lastSeq, CATCH_UP_BATCH);
            for (LotUpdate update : missed) {
                sendOnce(update);
            }
        } while (missed.size() == CATCH_UP_BATCH && !stopped);
    }

    private void followLive() throws IOException, InterruptedException {
        while (!stopped) {
            LotUpdate update = queue.poll(heartbeatMillis, TimeUnit.MILLISECONDS);
            if (update == null) {
                // Keeps proxies from closing a quiet connection, and finds out when the client is gone.
                emitter.send(SseEmitter.event().comment("heartbeat"));
            } else {
                sendOnce(update);
            }
        }
    }

    private void sendOnce(LotUpdate update) throws IOException {
        if (update.seq() <= lastSeq) {
            return;
        }
        emitter.send(SseEmitter.event()
                .id(Long.toString(update.seq()))
                .name("lot")
                .data(update, MediaType.APPLICATION_JSON));
        lastSeq = update.seq();
    }
}
