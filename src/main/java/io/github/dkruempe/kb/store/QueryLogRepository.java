package io.github.dkruempe.kb.store;

public interface QueryLogRepository {

    void log(QueryLogEntry entry);

    long count();

    /**
     * Share of logged queries that carry an answerability verdict. Old rows
     * (written before the v4 columns existed) have a NULL {@code answerable} and
     * are excluded from the numerator, so the ratio doubles as the fill rate of
     * the instrumentation.
     */
    AnswerabilityFillRate answerabilityFillRate();

    /** {@code total} rows, rows with a non-null {@code answerable}, and their ratio (0..1). */
    record AnswerabilityFillRate(long total, long answerable, double ratio) {
    }

    /**
     * Raw counters behind the online metrics. Latency percentiles are not
     * computed in SQL because Derby and H2 disagree on the window functions
     * that would be needed.
     */
    OnlineQueryCounts onlineQueryCounts();

    /** The same counters grouped by {@code product}; a null product is unscoped. */
    java.util.List<ProductQueryCounts> productQueryCounts();

    /** Non-null latency samples with their product label, for percentiles in Java. */
    java.util.List<LatencySample> latencySamples();

    /**
     * Recent per-stage timings. Fields are null when the stage did not run or
     * the row predates schema v8; the total latency sample remains the filter.
     */
    java.util.List<StageLatencySample> stageLatencySamples();

    /** {@code queries} rows, {@code zeroHits} with {@code hit_count=0}, and verdict counters. */
    record OnlineQueryCounts(long queries, long zeroHits, long rowsWithVerdict, long answerable) {
    }

    /** Per-product counters; {@code product} is null for unfiltered queries. */
    record ProductQueryCounts(String product, long queries, long zeroHits,
            long rowsWithVerdict, long answerable) {
    }

    /** One logged latency; {@code product} is null for unfiltered queries. */
    record LatencySample(String product, int latencyMs) {
    }

    /** One row's stage timings; null means the stage did not run or predates v8. */
    record StageLatencySample(Integer resolveMs, Integer embeddingMs, Integer luceneMs,
            Integer passageRerankMs, Integer crossEncoderMs, Integer answerabilityMs) {
    }

    /**
     * Uniform random sample of logged queries, reservoir-sampled in Java so the
     * SQL stays portable between Derby and H2. {@code seed} makes a sample
     * reproducible.
     */
    java.util.List<QueryLogRow> sample(int limit, long seed);

    /** One logged query without the derived answerability fields. */
    record QueryLogRow(long id, String queryText, String mode, Long topDocId) {
    }

    /**
     * Rows strictly older than {@code cutoff}. Retention counts before it
     * deletes so the dry run and the apply run see the same predicate.
     */
    default long countOlderThan(java.time.Instant cutoff) {
        return 0;
    }

    /** Deletes rows strictly older than {@code cutoff}; returns the row count. */
    default long deleteOlderThan(java.time.Instant cutoff) {
        return 0;
    }
}
