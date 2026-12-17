package io.github.dkruempe.kb.search;

import java.util.LinkedHashMap;
import java.util.Map;

import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.index.SearchOutcome;

/**
 * Bounded LRU of complete retrieval outcomes.
 *
 * <p>A repeated identical query must not re-run embedding, BM25/KNN, MMR,
 * rerank or snippet generation. The entry is keyed by the effective request
 * (after auto-mode, auto-scope and glossary expansion, which all happen before
 * retrieval), the caller's raw pre-expansion query, the German flag that skips
 * the cross-encoder, and the index generation. The raw query is part of the key
 * because the opt-in passage reranker scores with it: two phrasings that expand
 * to the same effective request must not share a reranked outcome. The
 * generation makes the cache correct without a TTL: once a refresh publishes
 * new documents, every older entry is dropped and can never be served. The
 * generation only moves forward: a slow pre-refresh search may miss, but it can
 * neither read nor evict entries stored for a newer generation.</p>
 *
 * <p>Synchronized access is enough here: searches are I/O-bound and the map is
 * tiny. The cache holds no query text beyond the keys and never logs it.</p>
 */
final class SearchResultCache {

    /** Everything that changes retrieval output for one index generation. */
    record Key(SearchRequest request, String rawQuery, boolean german, long generation,
            long rankingRevision) {
    }

    /** A cached outcome plus whether the passage cascade actually reordered it. */
    record Cached(SearchOutcome outcome, boolean passageReranked) {
    }

    /** Build the key once so the cache and the in-flight map agree exactly. */
    static Key key(SearchRequest request, String rawQuery, boolean german, long generation,
            long rankingRevision) {
        return new Key(request, rawQuery, german, generation, rankingRevision);
    }

    /** Backward-compatible helper for tests and callers without a profile revision. */
    static Key key(SearchRequest request, String rawQuery, boolean german, long generation) {
        return key(request, rawQuery, german, generation, 0L);
    }

    private final int capacity;
    private final Map<Key, Cached> entries;

    /**
     * Generation the current entries belong to; {@code null} before the first
     * access. Monotonic across {@link #clear()}: never reset to null, so an
     * old-generation writer can never re-seed the cache after a clear.
     */
    private Long generation;
    /**
     * Bumped on every {@link #clear()}. A writer captures it before retrieval
     * and passes it back to {@code put}; a stale writer is ignored even when
     * its index generation and ranking revision happen to match.
     */
    private long epoch;

    SearchResultCache(int capacity) {
        this.capacity = Math.max(0, capacity);
        this.entries = this.capacity == 0
                ? null
                : new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<Key, Cached> eldest) {
                        return size() > SearchResultCache.this.capacity;
                    }
                };
    }

    boolean enabled() {
        return entries != null;
    }

    int capacity() {
        return capacity;
    }

    synchronized long epoch() {
        return epoch;
    }

    synchronized int size() {
        return entries == null ? 0 : entries.size();
    }

    /**
     * The cached outcome, or null when disabled, stale or absent. A generation
     * older than the current one is a miss but must not clear newer entries: an
     * in-flight search can still be holding the pre-refresh generation.
     */
    synchronized SearchOutcome get(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration) {
        return get(request, rawQuery, german, indexGeneration, 0L);
    }

    synchronized SearchOutcome get(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration, long rankingRevision) {
        Cached cached = getEntry(
                key(request, rawQuery, german, indexGeneration, rankingRevision),
                indexGeneration);
        return cached == null ? null : cached.outcome();
    }

    /**
     * The cached entry (outcome plus cascade flag), or null when disabled,
     * stale or absent. A generation older than the current one is a miss but
     * must not clear newer entries: an in-flight search can still be holding
     * the pre-refresh generation.
     */
    synchronized Cached getEntry(Key key, long indexGeneration) {
        if (entries == null) {
            return null;
        }
        if (generation == null) {
            generation = indexGeneration;
            return null;
        }
        if (indexGeneration < generation) {
            // Pre-refresh reader: it cannot see the newer state, but it also
            // must not evict entries already stored for that state.
            return null;
        }
        if (indexGeneration > generation) {
            // A new index generation invalidates every earlier entry.
            entries.clear();
            generation = indexGeneration;
            return null;
        }
        return entries.get(key);
    }

    synchronized void put(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration, SearchOutcome outcome) {
        put(request, rawQuery, german, indexGeneration, 0L, epoch, outcome, false);
    }

    synchronized void put(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration, long rankingRevision, SearchOutcome outcome) {
        put(request, rawQuery, german, indexGeneration, rankingRevision, epoch, outcome, false);
    }

    synchronized void put(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration, long rankingRevision, SearchOutcome outcome,
            boolean passageReranked) {
        put(request, rawQuery, german, indexGeneration, rankingRevision, epoch, outcome,
                passageReranked);
    }

    synchronized void put(SearchRequest request, String rawQuery, boolean german,
            long indexGeneration, long rankingRevision, long capturedEpoch,
            SearchOutcome outcome, boolean passageReranked) {
        if (entries == null || outcome == null || capturedEpoch != epoch) {
            return;
        }
        if (generation == null) {
            generation = indexGeneration;
        } else if (indexGeneration < generation) {
            // The generation is monotonic: never write a pre-refresh outcome
            // over the current map.
            return;
        } else if (indexGeneration > generation) {
            entries.clear();
            generation = indexGeneration;
        }
        entries.put(key(request, rawQuery, german, indexGeneration, rankingRevision),
                new Cached(outcome, passageReranked));
    }

    synchronized void clear() {
        if (entries != null) {
            entries.clear();
        }
        epoch++;
    }
}
