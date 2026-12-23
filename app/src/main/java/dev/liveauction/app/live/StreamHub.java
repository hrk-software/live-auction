package dev.liveauction.app.live;

import dev.liveauction.app.web.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Knows who watches which lot in this app instance and hands them new events. */
@Component
class StreamHub {

    private static final int PUSH_BATCH = 200;
    private static final long HEARTBEAT_MILLIS = 15_000;

    /** Everyone watching one lot. {@code pushedSeq} is used only by the thread that calls push. */
    private static final class Channel {
        private final Set<StreamClient> clients = ConcurrentHashMap.newKeySet();
        private long pushedSeq;

        private Channel(long pushedSeq) {
            this.pushedSeq = pushedSeq;
        }
    }

    private final Map<Long, Channel> channels = new ConcurrentHashMap<>();
    private final LotFeed feed;
    private final Semaphore freeStreams;
    private final int maxPerAddress;
    private final Map<String, Integer> streamsPerAddress = new ConcurrentHashMap<>();
    private volatile boolean open = true;

    StreamHub(LotFeed feed, @Value("${auction.max-streams}") int maxStreams,
              @Value("${auction.max-streams-per-address}") int maxPerAddress) {
        this.feed = feed;
        this.freeStreams = new Semaphore(maxStreams);
        this.maxPerAddress = maxPerAddress;
    }

    /**
     * Opens a stream that starts after event {@code afterSeq}. {@code currentSeq} is the lot's last event,
     * read by the caller before this call, so nothing newer than it can be missed.
     */
    SseEmitter join(long lotId, long afterSeq, long currentSeq, String address) {
        reservePlace(address);
        SseEmitter emitter = new SseEmitter(0L); // no time limit: heartbeats find dead clients
        StreamClient client = new StreamClient(lotId, afterSeq, emitter, feed, HEARTBEAT_MILLIS);
        emitter.onCompletion(client::stop);

        // Register first, then let the client read what it missed. The other order could lose an event.
        channels.compute(lotId, (id, channel) -> {
            Channel joined = channel == null ? new Channel(currentSeq) : channel;
            joined.clients.add(client);
            return joined;
        });
        Thread.ofVirtual().name("stream-lot-" + lotId).start(() -> {
            try {
                client.run();
            } finally {
                leave(lotId, client);
                freePlace(address);
            }
        });
        return emitter;
    }

    private void leave(long lotId, StreamClient client) {
        channels.computeIfPresent(lotId, (id, channel) -> {
            channel.clients.remove(client);
            return channel.clients.isEmpty() ? null : channel;
        });
    }

    private void reservePlace(String address) {
        if (!open || !freeStreams.tryAcquire()) {
            throw refusal(HttpStatus.SERVICE_UNAVAILABLE, "No live updates available right now.");
        }
        if (streamsPerAddress.merge(address, 1, Integer::sum) > maxPerAddress) {
            freePlace(address);
            throw refusal(HttpStatus.TOO_MANY_REQUESTS, "Too many live updates are open from your address.");
        }
    }

    /** Removes an address that has no streams left, so the map does not grow forever. */
    private void freePlace(String address) {
        streamsPerAddress.computeIfPresent(address, (key, count) -> count == 1 ? null : count - 1);
        freeStreams.release();
    }

    private static ApiException refusal(HttpStatus status, String detail) {
        return new ApiException(status, "TOO_MANY_STREAMS", detail).withHeader("Retry-After", "5");
    }

    /**
     * Reads what is new on a lot once and gives it to everyone watching. Only the listener thread
     * calls this. It never waits for a client.
     */
    void push(long lotId) {
        Channel channel = channels.get(lotId);
        if (channel == null) {
            return;
        }
        List<LotUpdate> updates;
        do {
            updates = feed.after(lotId, channel.pushedSeq, PUSH_BATCH);
            for (LotUpdate update : updates) {
                channel.clients.forEach(client -> client.offer(update));
                channel.pushedSeq = update.seq();
            }
        } while (updates.size() == PUSH_BATCH);
    }

    /** Called after the database connection was down: notifications sent meanwhile are lost. */
    void pushAll() {
        channels.keySet().forEach(this::push);
    }

    void open() {
        open = true;
    }

    /** Ends all streams. Open streams would otherwise hold up a graceful shutdown. */
    void close() {
        open = false;
        channels.values().forEach(channel -> channel.clients.forEach(StreamClient::stop));
    }

    /** How many addresses have a stream open. */
    int addresses() {
        return streamsPerAddress.size();
    }

    int watching(long lotId) {
        Channel channel = channels.get(lotId);
        return channel == null ? 0 : channel.clients.size();
    }
}
