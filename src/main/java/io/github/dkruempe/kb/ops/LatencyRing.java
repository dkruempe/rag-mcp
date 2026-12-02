package io.github.dkruempe.kb.ops;

import java.util.Arrays;

/**
 * Bounded in-memory latency window for values that are only known after a
 * request finishes (MCP tool/HTTP, provenance refresh). The ring never writes
 * to Derby; it answers "what is happening now" next to the persisted
 * {@code query_log} search-core percentiles.
 *
 * <p>Percentiles use the same nearest-rank rule as {@code StatsService}: sort a
 * copy, {@code rank = ceil(p * n)}, index {@code rank - 1}. An empty ring
 * returns {@code null}, never 0.</p>
 */
public final class LatencyRing {

    private final long[] samples;
    private int size;
    private int next;

    public LatencyRing(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.samples = new long[capacity];
    }

    public synchronized void add(long nanos) {
        samples[next] = Math.max(0L, nanos);
        next = (next + 1) % samples.length;
        if (size < samples.length) {
            size++;
        }
    }

    public synchronized Snapshot snapshot() {
        if (size == 0) {
            return Snapshot.empty();
        }
        long[] copy = Arrays.copyOf(samples, size);
        Arrays.sort(copy);
        return new Snapshot(size, percentile(copy, 0.50), percentile(copy, 0.95));
    }

    private static Integer percentile(long[] sorted, double percentile) {
        int rank = (int) Math.ceil(percentile * sorted.length);
        int index = Math.max(0, Math.min(sorted.length - 1, rank - 1));
        return (int) (sorted[index] / 1_000_000L);
    }

    public record Snapshot(int count, Integer p50Ms, Integer p95Ms) {
        public static Snapshot empty() {
            return new Snapshot(0, null, null);
        }
    }
}
