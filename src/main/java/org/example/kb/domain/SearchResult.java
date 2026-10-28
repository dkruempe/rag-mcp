package org.example.kb.domain;

import java.time.Instant;
import java.util.List;

public record SearchResult(
        String query,
        String expandedQuery,
        List<SearchHit> hits,
        long totalMatches,
        int returned,
        boolean truncated,
        int offset,
        String mode,
        Instant retrievedAt) {

    /**
     * Compatibility constructor for callers that do not page; the result is
     * reported as the first page.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, String mode,
            Instant retrievedAt) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, 0, mode,
                retrievedAt);
    }

    public SearchResult {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
        expandedQuery = expandedQuery == null || expandedQuery.isBlank() ? query : expandedQuery;
        offset = Math.max(0, offset);
    }
}
