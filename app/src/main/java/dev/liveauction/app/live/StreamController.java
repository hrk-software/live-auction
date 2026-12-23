package dev.liveauction.app.live;

import dev.liveauction.app.lots.Lot;
import dev.liveauction.app.lots.Lots;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class StreamController {

    private static final int HISTORY_SIZE = 50;

    private final Lots lots;
    private final LotFeed feed;
    private final StreamHub hub;

    StreamController(Lots lots, LotFeed feed, StreamHub hub) {
        this.lots = lots;
        this.feed = feed;
        this.hub = hub;
    }

    /**
     * Spring sends HEAD requests here too. They are refused: their answers have no body, so a heartbeat
     * would never fail and the stream would stay open forever.
     */
    @GetMapping("/api/lots/{id}/stream")
    SseEmitter stream(@PathVariable long id,
                      @RequestHeader(name = "Last-Event-ID", required = false) Long lastEventId,
                      HttpMethod method, HttpServletRequest request, HttpServletResponse response)
            throws HttpRequestMethodNotSupportedException {
        if (method == HttpMethod.HEAD) {
            throw new HttpRequestMethodNotSupportedException("HEAD", List.of("GET"));
        }
        long current = lots.get(id).lastSeq();
        // A new client gets the latest event first. Every event carries the full public state, so a bid
        // that came between loading the page and opening the stream is not missed.
        // min: never wait for a number above what exists, for example after a database reset.
        long after = lastEventId == null ? current - 1 : Math.min(lastEventId, current);
        response.setHeader("X-Accel-Buffering", "no"); // nginx would hold events back otherwise
        return hub.join(id, Math.max(0, after), current, request.getRemoteAddr());
    }

    /** Newest first. Event numbers have no gaps, so the last 50 are simply the ones after last - 50. */
    @GetMapping("/api/lots/{id}/history")
    List<HistoryEntry> history(@PathVariable long id) {
        Lot lot = lots.get(id);
        return feed.after(id, Math.max(0, lot.lastSeq() - HISTORY_SIZE), HISTORY_SIZE)
                .stream()
                .map(HistoryEntry::of)
                .toList()
                .reversed();
    }
}
