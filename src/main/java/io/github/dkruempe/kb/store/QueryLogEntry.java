package io.github.dkruempe.kb.store;

import io.github.dkruempe.kb.domain.SearchTimings;

/**
 * One search request as it should appear in {@code query_log}.
 *
 * <p>The answerability fields ({@code answerable}, {@code confidence},
 * {@code answerabilityMethod}) are nullable because rows written before the
 * v4 migration do not have them; the logger fills them whenever a verdict
 * exists. {@code topChunkId} and {@code topScore} describe the first hit of the
 * returned page and are null for an empty page.
 *
 * <p>{@code mode} keeps its historical meaning (the mode that actually ran) so
 * existing series stay comparable. {@code resultMode} records the mode the
 * request asked for after auto-resolution: {@code deep} stays {@code deep}, and
 * a hybrid request that fell back to keyword stays {@code hybrid}. That keeps
 * requested-mode adoption measurable next to the resolved mode.
 */
public record QueryLogEntry(
        String queryText,
        String mode,
        Long topDocId,
        int hitCount,
        int latencyMs,
        String product,
        Boolean answerable,
        Double confidence,
        String answerabilityMethod,
        Long topChunkId,
        String expandedQuery,
        Double topScore,
        String resultMode,
        SearchTimings timings) {

    /** Compatibility constructor for callers that predate stage timings. */
    public QueryLogEntry(String queryText, String mode, Long topDocId, int hitCount,
            int latencyMs, String product, Boolean answerable, Double confidence,
            String answerabilityMethod, Long topChunkId, String expandedQuery,
            Double topScore, String resultMode) {
        this(queryText, mode, topDocId, hitCount, latencyMs, product, answerable, confidence,
                answerabilityMethod, topChunkId, expandedQuery, topScore, resultMode,
                SearchTimings.EMPTY);
    }
}
