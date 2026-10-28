package org.example.kb.index;

import java.util.List;

import org.example.kb.domain.SearchHit;

/**
 * Raw index result.
 *
 * <p>{@code totalMatches} is the number of hits that are actually reachable
 * after the per-document cap, independent of the requested page. It therefore
 * always agrees with paging: a page offset below {@code totalMatches} yields
 * hits, one at or beyond it yields none.
 *
 * <p>{@code candidateMatches} is the raw pre-cap count of the retrieval branch
 * (BM25 {@code totalHits}, fused candidate count, KNN {@code totalHits}), kept
 * so callers can still see how much the cap removed.
 */
public record SearchOutcome(List<SearchHit> hits, long totalMatches, long candidateMatches,
        String mode) {

    public SearchOutcome {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
    }

    /** Compatibility constructor: no separate raw count is available. */
    public SearchOutcome(List<SearchHit> hits, long totalMatches, String mode) {
        this(hits, totalMatches, totalMatches, mode);
    }
}
