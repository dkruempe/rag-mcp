package io.github.dkruempe.kb.index;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchStages;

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
 *
 * <p>{@code vectorScores} maps chunk id to the KNN branch's Lucene score
 * (Lucene's {@code (1+cos)/2} map) for the candidates the vector branch
 * returned. Fusion replaces the per-hit score with RRF, so without this map the
 * answerability features could not see semantic similarity in hybrid mode. It
 * is empty for keyword-only results and for callers that predate the field.
 *
 * <p>{@code stages} is a diagnostic view of the same pass. It is never read by
 * ranking and is empty for callers that predate the field.
 */
public record SearchOutcome(List<SearchHit> hits, long totalMatches, long candidateMatches,
        String mode, Evidence evidence, Map<Long, Double> vectorScores, SearchStages stages) {

    /**
     * Full chunk text of the best hit and of the first five hits. The
     * answerability gate uses it instead of the display snippet, so the verdict
     * does not change with {@code max_snippet_tokens}.
     */
    public record Evidence(String topHit, String window) {
    }

    public SearchOutcome {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
        vectorScores = vectorScores == null ? Map.of() : Map.copyOf(vectorScores);
        stages = stages == null ? SearchStages.EMPTY : stages;
    }

    public SearchOutcome(List<SearchHit> hits, long totalMatches, long candidateMatches,
            String mode, Evidence evidence, Map<Long, Double> vectorScores) {
        this(hits, totalMatches, candidateMatches, mode, evidence, vectorScores,
                SearchStages.EMPTY);
    }

    public SearchOutcome(List<SearchHit> hits, long totalMatches, long candidateMatches,
            String mode, Evidence evidence) {
        this(hits, totalMatches, candidateMatches, mode, evidence, Map.of(),
                SearchStages.EMPTY);
    }

    public SearchOutcome(List<SearchHit> hits, long totalMatches, long candidateMatches,
            String mode) {
        this(hits, totalMatches, candidateMatches, mode, null, Map.of(), SearchStages.EMPTY);
    }

    /** Compatibility constructor: no separate raw count is available. */
    public SearchOutcome(List<SearchHit> hits, long totalMatches, String mode) {
        this(hits, totalMatches, totalMatches, mode, null, Map.of(), SearchStages.EMPTY);
    }
}
