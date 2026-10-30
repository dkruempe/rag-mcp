package org.example.kb.store;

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
 * existing series stay comparable. {@code resultMode} records the same value
 * explicitly, next to the requested product, so answerability analysis does not
 * have to depend on the older column's semantics.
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
        String resultMode) {
}
