package org.example.kb.store;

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
     * Uniform random sample of logged queries, reservoir-sampled in Java so the
     * SQL stays portable between Derby and H2. {@code seed} makes a sample
     * reproducible.
     */
    java.util.List<QueryLogRow> sample(int limit, long seed);

    /** One logged query without the derived answerability fields. */
    record QueryLogRow(long id, String queryText, String mode, Long topDocId) {
    }
}
