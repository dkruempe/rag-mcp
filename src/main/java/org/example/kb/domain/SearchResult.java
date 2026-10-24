package org.example.kb.domain;

import java.time.Instant;
import java.util.List;

public record SearchResult(
        String query,
        List<SearchHit> hits,
        long totalMatches,
        int returned,
        boolean truncated,
        Instant retrievedAt) {

    public SearchResult {
        hits = List.copyOf(hits);
    }
}
