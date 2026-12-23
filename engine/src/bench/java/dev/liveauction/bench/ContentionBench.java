package dev.liveauction.bench;

import dev.liveauction.engine.BidResult;
import dev.liveauction.engine.BiddingEngine;
import dev.liveauction.engine.LotAudit;
import dev.liveauction.engine.PlaceBid;
import dev.liveauction.engine.TestDatabase;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Compares three ways to take bids: naive (no lock), optimistic (version check and retry) and the real
 * engine (row lock). First everyone bids on one lot, then the same number of bids is spread over many lots.
 *
 * <pre>ContentionBench &lt;jdbc url&gt; &lt;user&gt; &lt;password&gt; [threads] [bids per run] [lots] [runs]</pre>
 *
 * <p>Every strategy gets the same requests in the same order. Each bid is meant to beat all earlier ones,
 * but with several threads some arrive late and are refused, as in a real auction. Threads send the next
 * bid as soon as the last one is answered, so latency includes waiting for the lock. The strategies take
 * turns and the order changes every round, so a slow moment on the machine does not hit only one of them.
 * One extra round at the start is a warm-up and is not counted.
 *
 * <p>{@link LotAudit} checks every lot after every run. "broken" is the number of broken truths it found.
 */
public final class ContentionBench {

    private enum Strategy { NAIVE, OPTIMISTIC, ROW_LOCK }

    private static final long STARTING_PRICE = 10_000_00;
    /** Twice the increment at this price: always enough to beat the bid before. */
    private static final long RAISE = 500_00;

    private final String url;
    private final String user;
    private final String password;
    private final int threads;
    private final int bids;
    private final int runs;

    private ContentionBench(String url, String user, String password, int threads, int bids, int runs) {
        this.url = url;
        this.user = user;
        this.password = password;
        this.threads = threads;
        this.bids = bids;
        this.runs = runs;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: ContentionBench <jdbc url> <user> <password> "
                    + "[threads=16] [bids=4000] [lots=200] [runs=5]");
            System.exit(2);
        }
        int threads = number(args, 3, 16);
        int bids = number(args, 4, 4_000);
        int lots = number(args, 5, 200);
        int runs = number(args, 6, 5);
        ContentionBench bench = new ContentionBench(args[0], args[1], args[2], threads, bids, runs);
        System.out.printf("%d threads, %d bids per run, %d counted runs after 1 warm-up, %d CPU cores, Java %s%n",
                threads, bids, runs, Runtime.getRuntime().availableProcessors(), Runtime.version());
        bench.compare("One hot lot", 1);
        bench.compare(lots + " lots", lots);
    }

    private static int number(String[] args, int index, int fallback) {
        return args.length > index ? Integer.parseInt(args[index]) : fallback;
    }

    private void compare(String title, int lots) throws Exception {
        System.out.printf("%n%s%n%s%n", title, Measurement.header());
        Map<Strategy, List<Measurement>> results = new EnumMap<>(Strategy.class);
        Strategy[] strategies = Strategy.values();
        for (int round = 0; round <= runs; round++) {
            for (int i = 0; i < strategies.length; i++) {
                Strategy strategy = strategies[(round + i) % strategies.length];
                Measurement run = run(strategy, lots);
                System.out.println(run.row(strategy.name(), round == 0 ? "warm-up" : Integer.toString(round)));
                if (round > 0) {
                    results.computeIfAbsent(strategy, key -> new ArrayList<>()).add(run);
                }
            }
        }
        for (Strategy strategy : strategies) {
            System.out.println(Measurement.median(results.get(strategy)).row(strategy.name(), "median"));
        }
    }

    /** One run on a new, empty schema. */
    private Measurement run(Strategy strategy, int lots) throws Exception {
        try (TestDatabase database = new TestDatabase(url, user, password, threads)) {
            if (strategy == Strategy.NAIVE) {
                removeSafetyNet(database);
            }
            Function<PlaceBid, BidResult> engine;
            LongSupplier retries;
            if (strategy == Strategy.ROW_LOCK) {
                engine = new BiddingEngine(database.dataSource(), Clock.systemUTC())::place;
                retries = () -> 0;
            } else {
                UnlockedEngine unlocked = new UnlockedEngine(database.dataSource(), strategy == Strategy.OPTIMISTIC);
                engine = unlocked::place;
                retries = unlocked::retries;
            }

            List<Long> lotIds = new ArrayList<>();
            Instant now = Instant.now();
            for (int i = 0; i < lots; i++) {
                lotIds.add(database.newLot(STARTING_PRICE, 0, now.minusSeconds(60), now.plus(Duration.ofDays(1)), 30));
            }
            List<PlaceBid> requests = requests(lotIds, database.newBidders(threads));

            database.openAllConnections();
            long[] latencies = new long[bids];
            AtomicInteger accepted = new AtomicInteger();
            long elapsed = sendAll(requests, engine, latencies, accepted);

            LotAudit audit = new LotAudit(database.dataSource());
            long broken = lotIds.stream().mapToLong(lot -> audit.check(lot).size()).sum();
            return Measurement.of(accepted.get(), latencies, elapsed, retries.getAsLong(), broken);
        }
    }

    /**
     * The unique (lot, seq) keys would turn most naive mistakes into errors. This shows what happens
     * without them. Plain indexes take their place, so the naive strategy does not get cheaper writes.
     */
    private static void removeSafetyNet(TestDatabase database) throws SQLException {
        database.execute("""
                ALTER TABLE bid DROP CONSTRAINT bid_lot_id_seq_key;
                ALTER TABLE lot_event DROP CONSTRAINT lot_event_pkey;
                CREATE INDEX ON bid (lot_id, seq);
                CREATE INDEX ON lot_event (lot_id, seq);
                """);
    }

    /** The fixed random seed gives every strategy and every run the same lots in the same order. */
    private List<PlaceBid> requests(List<Long> lots, List<Long> bidders) {
        Random random = new Random(42);
        long[] nextMax = new long[lots.size()];
        List<PlaceBid> requests = new ArrayList<>();
        for (int i = 0; i < bids; i++) {
            int lot = random.nextInt(lots.size());
            nextMax[lot] += RAISE;
            requests.add(new PlaceBid(lots.get(lot), bidders.get(i % bidders.size()),
                    STARTING_PRICE + nextMax[lot], UUID.randomUUID()));
        }
        return requests;
    }

    private long sendAll(List<PlaceBid> requests, Function<PlaceBid, BidResult> engine, long[] latencies,
                         AtomicInteger accepted) throws Exception {
        AtomicInteger next = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> workers = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                workers.add(executor.submit(() -> {
                    start.await();
                    for (int n = next.getAndIncrement(); n < requests.size(); n = next.getAndIncrement()) {
                        long sent = System.nanoTime();
                        BidResult result = engine.apply(requests.get(n));
                        latencies[n] = System.nanoTime() - sent;
                        if (result instanceof BidResult.Accepted) {
                            accepted.incrementAndGet();
                        }
                    }
                    return null;
                }));
            }
            long begin = System.nanoTime();
            start.countDown();
            for (Future<?> worker : workers) {
                worker.get();
            }
            return System.nanoTime() - begin;
        }
    }
}
