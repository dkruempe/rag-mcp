package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class KbReadCacheTest {

    private final StatsService stats = mock(StatsService.class);
    private final RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final KbProperties properties = new KbProperties();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-08T12:00:00Z"));
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final KbReadCache cache =
            new KbReadCache(stats, runtimeStatus, indexState, documents, properties, clock, executor);

    @AfterEach
    void close() {
        cache.close();
    }

    @Test
    void firstStatsCallComputesAndLaterCallsReadTheCache() {
        stubStats(1L);
        stubHealth();

        KbReadCache.CachedStats first = cache.stats();
        KbReadCache.CachedStats second = cache.stats();

        assertThat(first.stats()).isSameAs(second.stats());
        assertThat(first.stale()).isFalse();
        verify(stats, times(1)).stats();
    }

    @Test
    void healthUsesTheSameCachedStatus() {
        stubStats(1L);
        stubHealth();

        cache.health();
        cache.health();

        verify(runtimeStatus, times(1)).status();
    }

    @Test
    void indexGenerationChangeMarksTheOldValueStaleAndRefreshesInBackground() throws Exception {
        stubStats(1L);
        when(indexState.load()).thenReturn(
                new IndexState(1L, 1L, 10L, Instant.parse("2026-11-08T12:00:00Z")));
        KbReadCache.CachedStats first = cache.stats();
        assertThat(first.stale()).isFalse();

        when(indexState.load()).thenReturn(
                new IndexState(2L, 2L, 10L, Instant.parse("2026-11-08T12:01:00Z")));
        KbReadCache.CachedStats stale = cache.stats();

        assertThat(stale.stale()).isTrue();
        await(() -> cache.stats().derbyRev() == 2L && !cache.stats().stale());
        // The first background refresh is required. A concurrent stale read may
        // legitimately schedule another one before the refreshed value is
        // visible, so the exact number is not a contract.
        verify(stats, org.mockito.Mockito.atLeast(2)).stats();
    }

    @Test
    void ttlRefreshReturnsTheOldValueFirst() throws Exception {
        stubStats(1L);
        stubHealth();
        cache.stats();
        clock.advance(Duration.ofSeconds(31));

        KbReadCache.CachedStats stale = cache.stats();
        assertThat(stale.stale()).isTrue();
        await(() -> !cache.stats().stale());
        // The first background refresh is required. A concurrent stale read may
        // legitimately schedule another one before the refreshed value is
        // visible, so the exact number is not a contract.
        verify(stats, org.mockito.Mockito.atLeast(2)).stats();
    }

    private void stubStats(long documentsCount) {
        when(indexState.load()).thenReturn(
                new IndexState(1L, 1L, 10L, Instant.parse("2026-11-08T12:00:00Z")));
        when(stats.stats()).thenReturn(new StatsService.KbStats(
                documentsCount, 10, 10, 1, 1, Instant.parse("2026-11-08T12:00:00Z"),
                Instant.parse("2026-11-08T12:00:00Z"), 0, 0, "none", false, java.util.List.of()));
        when(stats.answerabilityFillRate()).thenReturn(
                new QueryLogRepository.AnswerabilityFillRate(1, 1, 1.0));
        when(stats.chunkKinds()).thenReturn(Map.of(ChunkKind.PROSE, 10L));
        when(documents.countChunksBySource()).thenReturn(Map.of());
    }

    private void stubHealth() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, java.util.List.of(), "none", Map.of()));
    }

    private static void await(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("cache refresh did not complete in time");
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
