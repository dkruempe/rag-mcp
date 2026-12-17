package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.index.SearchOutcome;
import org.junit.jupiter.api.Test;

class SearchResultCacheTest {

    @Test
    void identicalKeyReturnsTheCachedOutcomeAndTheRequestIsPartOfTheKey() {
        SearchResultCache cache = new SearchResultCache(4);
        SearchOutcome outcome = outcome(101L);
        cache.put(request("alpha", 5, 0), "alpha", false, 1L, outcome);

        assertThat(cache.get(request("alpha", 5, 0), "alpha", false, 1L)).isSameAs(outcome);
        // top_k, offset, the raw query, the German flag and the generation all
        // change the key.
        assertThat(cache.get(request("alpha", 10, 0), "alpha", false, 1L)).isNull();
        assertThat(cache.get(request("alpha", 5, 1), "alpha", false, 1L)).isNull();
        assertThat(cache.get(request("alpha", 5, 0), "lock", false, 1L)).isNull();
        assertThat(cache.get(request("alpha", 5, 0), "alpha", true, 1L)).isNull();
        assertThat(cache.get(request("alpha", 5, 0), "alpha", false, 2L)).isNull();
    }

    @Test
    void aRankingRevisionMakesEveryOlderEntryAMiss() {
        SearchResultCache cache = new SearchResultCache(4);
        SearchOutcome stale = outcome(1L);
        SearchOutcome fresh = outcome(2L);
        cache.put(request("a", 5, 0), "a", false, 1L, 0L, stale);

        assertThat(cache.get(request("a", 5, 0), "a", false, 1L, 0L)).isSameAs(stale);
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L, 1L)).isNull();

        cache.put(request("a", 5, 0), "a", false, 1L, 1L, fresh);
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L, 1L)).isSameAs(fresh);
    }

    @Test
    void sameEffectiveRequestWithADifferentRawQueryIsAMiss() {
        SearchResultCache cache = new SearchResultCache(4);
        // Both raw phrasings expand to the same effective request; the passage
        // reranker scores with the raw one, so the entries must not be shared.
        SearchRequest effective = request("lock table", 5, 0);
        cache.put(effective, "lock", false, 1L, outcome(1L));

        assertThat(cache.get(effective, "lock", false, 1L)).isNotNull();
        assertThat(cache.get(effective, "lock table", false, 1L)).isNull();
    }

    @Test
    void evictsTheLeastRecentlyUsedEntryAtCapacity() {
        SearchResultCache cache = new SearchResultCache(2);
        cache.put(request("a", 5, 0), "a", false, 1L, outcome(1L));
        cache.put(request("b", 5, 0), "b", false, 1L, outcome(2L));
        // Touch "a" so "b" becomes the least recently used entry.
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNotNull();
        cache.put(request("c", 5, 0), "c", false, 1L, outcome(3L));

        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.get(request("b", 5, 0), "b", false, 1L)).isNull();
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNotNull();
        assertThat(cache.get(request("c", 5, 0), "c", false, 1L)).isNotNull();
    }

    @Test
    void aNewGenerationDropsEveryOlderEntry() {
        SearchResultCache cache = new SearchResultCache(4);
        cache.put(request("a", 5, 0), "a", false, 1L, outcome(1L));
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNotNull();

        // Reading under a newer generation clears the stale map, so switching
        // back to the old generation can never resurrect an entry.
        assertThat(cache.get(request("a", 5, 0), "a", false, 2L)).isNull();
        assertThat(cache.size()).isZero();
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNull();
    }

    @Test
    void aLowerGenerationCanNeitherReadNorEvictNewerEntries() {
        SearchResultCache cache = new SearchResultCache(4);
        SearchOutcome newer = outcome(2L);
        cache.put(request("a", 5, 0), "a", false, 2L, newer);

        // A pre-refresh search (gen 1) must miss without clearing gen 2.
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNull();
        cache.put(request("b", 5, 0), "b", false, 1L, outcome(1L));
        assertThat(cache.size()).isEqualTo(1);

        // The newer entry is still there and still readable.
        assertThat(cache.get(request("a", 5, 0), "a", false, 2L)).isSameAs(newer);
        assertThat(cache.get(request("b", 5, 0), "b", false, 2L)).isNull();
        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    void clearIsMonotonicAndRejectsAStaleWriter() {
        SearchResultCache cache = new SearchResultCache(4);
        cache.put(request("a", 5, 0), "a", false, 2L, 0L, outcome(1L));
        long epochBeforeClear = cache.epoch();

        // Interleaving: a retrieval captured its epoch before clear; clear
        // empties the cache; the stale retrieval then tries to store its old
        // outcome under the same generation.
        cache.clear();
        cache.put(request("a", 5, 0), "a", false, 2L, 0L, epochBeforeClear,
                outcome(2L), false);
        assertThat(cache.size()).isZero();
        assertThat(cache.get(request("a", 5, 0), "a", false, 2L, 0L)).isNull();

        // The generation stays monotonic across clear: an old-generation write
        // with a fresh epoch still cannot re-seed the cache.
        cache.put(request("old", 5, 0), "old", false, 1L, 0L, outcome(3L));
        assertThat(cache.size()).isZero();

        SearchOutcome fresh = outcome(4L);
        cache.put(request("a", 5, 0), "a", false, 2L, 0L, fresh);
        assertThat(cache.get(request("a", 5, 0), "a", false, 2L, 0L)).isSameAs(fresh);
    }

    @Test
    void zeroCapacityDisablesTheCache() {
        SearchResultCache cache = new SearchResultCache(0);

        assertThat(cache.enabled()).isFalse();
        cache.put(request("a", 5, 0), "a", false, 1L, outcome(1L));

        assertThat(cache.size()).isZero();
        assertThat(cache.get(request("a", 5, 0), "a", false, 1L)).isNull();
    }

    private static SearchRequest request(String query, int topK, int offset) {
        return new SearchRequest(query, topK, "keyword", null, null, null, 200, offset, null);
    }

    private static SearchOutcome outcome(long chunkId) {
        SearchHit hit = new SearchHit(chunkId, chunkId * 10, "Title", "uri", "demo", "1.0",
                "PUBLIC_WEB", "APACHE2", "en", "Manual > Title", 1.0, "snippet", 1, 20);
        return new SearchOutcome(List.of(hit), 1, 1, "keyword");
    }
}
