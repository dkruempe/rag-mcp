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
}
