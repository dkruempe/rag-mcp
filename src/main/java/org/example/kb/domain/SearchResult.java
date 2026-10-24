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
        String mode,
        Instant retrievedAt) {

    public SearchResult {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
        expandedQuery = expandedQuery == null || expandedQuery.isBlank() ? query : expandedQuery;
    }
}
