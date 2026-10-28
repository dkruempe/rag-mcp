package org.example.kb.domain;

import java.time.Instant;
import java.util.List;

/**
 * Paged search result.
 *
 * <p>{@code totalMatches} counts the hits reachable after the per-document cap
 * and is window-independent, so {@code offset + returned < totalMatches}
 * exactly means "another page exists". {@code candidateMatches} is the raw
 * pre-cap count of the retrieval branch and is informational only.
 */
public record SearchResult(
        String query,
        String expandedQuery,
        List<SearchHit> hits,
        long totalMatches,
        int returned,
        boolean truncated,
        int offset,
        String mode,
        Instant retrievedAt,
        long candidateMatches) {

    /** Compatibility constructor: {@code candidateMatches} defaults to the reachable total. */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, totalMatches);
    }

    /**
     * Compatibility constructor for callers that do not page; the result is
     * reported as the first page.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, String mode,
            Instant retrievedAt) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, 0, mode,
                retrievedAt, totalMatches);
    }

    public SearchResult {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
        expandedQuery = expandedQuery == null || expandedQuery.isBlank() ? query : expandedQuery;
        offset = Math.max(0, offset);
    }
}
