package io.github.dkruempe.kb.domain;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Paged search result.
 *
 * <p>{@code totalMatches} counts the hits reachable after the per-document cap
 * and is window-independent, so {@code offset + returned < totalMatches}
 * exactly means "another page exists". {@code candidateMatches} is the raw
 * pre-cap count of the retrieval branch and is informational only.
 *
 * <p>{@code confidence}, {@code answerable} and {@code answerabilityReason}
 * come from the answerability gate; {@code answerabilityMethod} names the gate
 * that produced them. {@code passageReranked} reports whether the opt-in
 * passage cascade actually reordered the candidate prefix (it is false for
 * every mode that does not run it). Constructors that predate these fields
 * default to "answerable, no confidence" so callers never warn about results
 * that were not evaluated.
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
        long candidateMatches,
        double confidence,
        boolean answerable,
        String answerabilityReason,
        String answerabilityMethod,
        boolean passageReranked,
        double coverageV1,
        String confidenceBasis,
        @JsonIgnore SearchTimings timings) {

    /** Reason used by constructors that predate the answerability gate. */
    public static final String UNSPECIFIED_REASON = "unspecified";

    /**
     * Compatibility constructor for callers that predate {@link SearchTimings}.
     * They get no stage breakdown, only the existing latency/answerability view.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, long candidateMatches, double confidence, boolean answerable,
            String answerabilityReason, String answerabilityMethod, boolean passageReranked,
            double coverageV1, String confidenceBasis) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, candidateMatches, confidence, answerable, answerabilityReason,
                answerabilityMethod, passageReranked, coverageV1, confidenceBasis,
                SearchTimings.EMPTY);
    }

    /** Method used by constructors that predate the method field. */
    public static final String UNSPECIFIED_METHOD = "unspecified";

    /** Basis of the reported {@code confidence}: unweighted v1 term coverage. */
    public static final String CONFIDENCE_BASIS_TERM_COVERAGE = "term_coverage_v1";

    /** Basis of the reported {@code confidence}: IDF-weighted evidence coverage. */
    public static final String CONFIDENCE_BASIS_IDF = "idf_coverage";

    /**
     * Compatibility constructor for callers that predate {@code coverageV1} and
     * {@code confidenceBasis}: the old scalar was the only confidence, so it is
     * also the reported v1 coverage.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, long candidateMatches, double confidence, boolean answerable,
            String answerabilityReason, String answerabilityMethod, boolean passageReranked) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, candidateMatches, confidence, answerable, answerabilityReason,
                answerabilityMethod, passageReranked, confidence, CONFIDENCE_BASIS_TERM_COVERAGE);
    }

    /**
     * Compatibility constructor for callers that predate {@code passageReranked}.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, long candidateMatches, double confidence, boolean answerable,
            String answerabilityReason, String answerabilityMethod) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, candidateMatches, confidence, answerable, answerabilityReason,
                answerabilityMethod, false);
    }

    /** Compatibility constructor: no answerability method is recorded. */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, long candidateMatches, double confidence, boolean answerable,
            String answerabilityReason) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, candidateMatches, confidence, answerable, answerabilityReason,
                UNSPECIFIED_METHOD);
    }

    /** Compatibility constructor: {@code candidateMatches} defaults to the reachable total. */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, long candidateMatches) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, candidateMatches, 0.0, true, UNSPECIFIED_REASON);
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

    /**
     * Compatibility constructor for callers that page but do not run the
     * answerability gate: no confidence, and answerable defaults to true so no
     * caller starts warning about results it never evaluated.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, totalMatches);
    }

    /**
     * Compatibility constructor for callers that ran the answerability gate
     * before {@code candidateMatches} was reported.
     */
    public SearchResult(String query, String expandedQuery, List<SearchHit> hits,
            long totalMatches, int returned, boolean truncated, int offset, String mode,
            Instant retrievedAt, double confidence, boolean answerable,
            String answerabilityReason) {
        this(query, expandedQuery, hits, totalMatches, returned, truncated, offset, mode,
                retrievedAt, totalMatches, confidence, answerable, answerabilityReason);
    }

    public SearchResult {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
        expandedQuery = expandedQuery == null || expandedQuery.isBlank() ? query : expandedQuery;
        offset = Math.max(0, offset);
        confidence = Double.isNaN(confidence) ? 0.0 : Math.max(0.0, Math.min(1.0, confidence));
        coverageV1 = Double.isNaN(coverageV1) ? 0.0 : Math.max(0.0, Math.min(1.0, coverageV1));
        answerabilityReason = answerabilityReason == null || answerabilityReason.isBlank()
                ? UNSPECIFIED_REASON
                : answerabilityReason;
        answerabilityMethod = answerabilityMethod == null || answerabilityMethod.isBlank()
                ? UNSPECIFIED_METHOD
                : answerabilityMethod;
        confidenceBasis = confidenceBasis == null || confidenceBasis.isBlank()
                ? CONFIDENCE_BASIS_TERM_COVERAGE
                : confidenceBasis;
        timings = timings == null ? SearchTimings.EMPTY : timings;
    }
}
