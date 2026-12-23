package dev.liveauction.bench;

import java.util.Arrays;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * The numbers of one run. bids/s counts only accepted bids; answers/s also counts refused ones, which are
 * cheaper because they write nothing. Latency covers every request from start to answer, retries included.
 */
record Measurement(int accepted, int refused, double bidsPerSecond, double answersPerSecond, double p50, double p95,
                   double p99, long retries, long brokenTruths) {

    static Measurement of(int accepted, long[] latencyNanos, long elapsedNanos, long retries, long brokenTruths) {
        long[] sorted = latencyNanos.clone();
        Arrays.sort(sorted);
        return new Measurement(accepted, sorted.length - accepted, accepted * 1e9 / elapsedNanos,
                sorted.length * 1e9 / elapsedNanos, percentile(sorted, 50),
                percentile(sorted, 95), percentile(sorted, 99), retries, brokenTruths);
    }

    /** The median of each column on its own. */
    static Measurement median(List<Measurement> runs) {
        return new Measurement((int) median(runs, Measurement::accepted), (int) median(runs, Measurement::refused),
                median(runs, Measurement::bidsPerSecond), median(runs, Measurement::answersPerSecond),
                median(runs, Measurement::p50), median(runs, Measurement::p95),
                median(runs, Measurement::p99), (long) median(runs, Measurement::retries),
                (long) median(runs, Measurement::brokenTruths));
    }

    private static double median(List<Measurement> runs, ToDoubleFunction<Measurement> column) {
        double[] values = runs.stream().mapToDouble(column).sorted().toArray();
        return values[values.length / 2];
    }

    private static double percentile(long[] sorted, int percent) {
        int index = (int) Math.ceil(sorted.length * percent / 100.0) - 1;
        return sorted[index] / 1e6;
    }

    static String header() {
        return String.format("%-12s %-7s %9s %8s %8s %10s %8s %8s %8s %8s %7s", "strategy", "run", "accepted",
                "refused", "bids/s", "answers/s", "p50 ms", "p95 ms", "p99 ms", "retries", "broken");
    }

    String row(String strategy, String run) {
        return String.format("%-12s %-7s %9d %8d %8.0f %10.0f %8.2f %8.2f %8.2f %8d %7d", strategy, run, accepted,
                refused, bidsPerSecond, answersPerSecond, p50, p95, p99, retries, brokenTruths);
    }
}
