package io.github.dkruempe.kb.domain;

/**
 * Per-search timing breakdown.
 *
 * <p>{@code totalMs} is the existing search-core latency (the value logged as
 * {@code query_log.latency_ms}); it starts after auto-mode/scope resolution and
 * ends before the query-log write and result construction. The stage fields are
 * measured independently and are {@code null} when the stage did not run (cache
 * hit, keyword-only request, rerank not applicable). They are <em>not</em>
 * additive: resolution, logging and result construction are outside the total,
 * and cache-wait overlaps the leader's work.</p>
 *
 * <p>{@code cacheHit}/{@code coalesced} are {@code null} when the result cache
 * is disabled, so callers can distinguish "not cached" from "cache miss".</p>
 */
public record SearchTimings(
        int totalMs,
        Integer resolveMs,
        Integer embeddingMs,
        Integer luceneMs,
        Integer passageRerankMs,
        Integer crossEncoderMs,
        Integer answerabilityMs,
        Boolean cacheHit,
        Boolean coalesced,
        int attempts) {

    public static final SearchTimings EMPTY = new SearchTimings(
            0, null, null, null, null, null, null, null, null, 1);

    public SearchTimings {
        totalMs = Math.max(0, totalMs);
        attempts = Math.max(1, attempts);
    }
}
