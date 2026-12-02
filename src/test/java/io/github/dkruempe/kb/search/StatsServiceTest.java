package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@code kb_stats} is the single aggregate: it must expose vectors and covered
 * chunks separately (identical chunk text shares one cached vector) plus the
 * failure counters that used to require {@code kb_health}.
 */
class StatsServiceTest {

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SourceRepository sources = mock(SourceRepository.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final QueryLogRepository queryLog = mock(QueryLogRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final SearchIndex index = mock(SearchIndex.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);

    private StatsService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new StatsService(documents, chunks, sources, indexState, queryLog,
                skippedItems, index, embeddings);
        when(indexState.load()).thenReturn(
                new IndexState(12L, 7L, 34_791L, Instant.parse("2026-10-24T10:00:00Z")));
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(34_791L, 2));
        when(chunks.countActive()).thenReturn(34_791L);
        when(documents.count()).thenReturn(178L);
        when(documents.countByStatus(DocumentStatus.FAILED)).thenReturn(3L);
        when(skippedItems.countUnresolved()).thenReturn(5L);
        when(queryLog.count()).thenReturn(42L);
        when(queryLog.onlineQueryCounts())
                .thenReturn(new QueryLogRepository.OnlineQueryCounts(0, 0, 0, 0));
        when(queryLog.productQueryCounts()).thenReturn(List.of());
        when(queryLog.latencySamples()).thenReturn(List.of());
        when(queryLog.stageLatencySamples()).thenReturn(List.of());
        when(embeddings.modelId()).thenReturn("multilingual-e5-small");
        when(sources.findAllSummaries()).thenReturn(List.of(
                new SourceSummary(1L, SourceKind.IBM_DOCS, "ibm-db2", null, "IBM_COPYRIGHT",
                        true, null, 178L)));
        when(documents.attachVersions(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void exposesStagePercentilesWithPerStagePopulations() {
        when(queryLog.latencySamples()).thenReturn(List.of(
                new QueryLogRepository.LatencySample("db2", 40),
                new QueryLogRepository.LatencySample("db2", 60)));
        when(queryLog.stageLatencySamples()).thenReturn(List.of(
                new QueryLogRepository.StageLatencySample(2, 10, 20, null, null, 5),
                new QueryLogRepository.StageLatencySample(4, 14, 30, 8, null, 7)));

        StatsService.OnlineMetrics online = service.onlineMetrics();

        assertThat(online.stages().sampleCount()).isEqualTo(2);
        assertThat(online.stages().resolveP50Ms()).isEqualTo(2);
        assertThat(online.stages().embeddingP95Ms()).isEqualTo(14);
        assertThat(online.stages().luceneP50Ms()).isEqualTo(20);
        assertThat(online.stages().passageRerankP50Ms()).isEqualTo(8);
        assertThat(online.stages().crossEncoderP50Ms()).isNull();
        assertThat(online.stages().answerabilityP95Ms()).isEqualTo(7);
    }

    @Test
    void provenanceUsesOnlyIndexStateAndMapsEpochToNull() {
        assertThat(service.provenance()).isEqualTo(new StatsService.Provenance(
                12L, 7L, 34_791L, Instant.parse("2026-10-24T10:00:00Z")));
        when(indexState.load()).thenReturn(IndexState.empty());
        assertThat(service.provenance().updatedAt()).isNull();
    }

    @Test
    void aggregatesCoverageFailuresQueriesAndSources() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.cachedCount()).thenReturn(34_746L);
        when(embeddings.coveredCount()).thenReturn(34_791L);

        StatsService.KbStats stats = service.stats();

        assertThat(stats.documents()).isEqualTo(178L);
        assertThat(stats.chunks()).isEqualTo(34_791L);
        assertThat(stats.indexedChunks()).isEqualTo(34_791L);
        assertThat(stats.embeddedVectors()).isEqualTo(34_746L);
        assertThat(stats.coveredChunks()).isEqualTo(34_791L);
        assertThat(stats.embeddingCoverageRatio()).isEqualTo(1.0);
        assertThat(stats.failedDocuments()).isEqualTo(3L);
        assertThat(stats.unresolvedSkippedItems()).isEqualTo(5L);
        assertThat(stats.queryCount()).isEqualTo(42L);
        assertThat(stats.sources()).hasSize(1);
        // Deprecated alias still returns distinct vectors, not chunks.
        assertThat(stats.embeddedChunks()).isEqualTo(34_746L);
    }

    @Test
    void reusesRuntimeStatusCountsWithoutRepeatingDerbyQueries() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.modelId()).thenReturn("multilingual-e5-small");
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.READY, List.of(), "",
                Map.ofEntries(
                        Map.entry("documents", 178L),
                        Map.entry("chunks", 34_791L),
                        Map.entry("indexed_chunks", 34_791L),
                        Map.entry("derby_rev", 12L),
                        Map.entry("lucene_gen", 7L),
                        Map.entry("indexed_at", "2026-10-24T10:00:00Z"),
                        Map.entry("embedded_vectors", 34_746L),
                        Map.entry("covered_chunks", 34_791L),
                        Map.entry("embedding_coverage_ratio", 1.0),
                        Map.entry("embedding_model", "multilingual-e5-small"),
                        Map.entry("failed_documents", 3L),
                        Map.entry("unresolved_skipped_items", 5L)));

        StatsService.KbStats stats = service.stats(status);

        assertThat(stats.documents()).isEqualTo(178L);
        assertThat(stats.chunks()).isEqualTo(34_791L);
        assertThat(stats.indexedChunks()).isEqualTo(34_791L);
        assertThat(stats.derbyRev()).isEqualTo(12L);
        assertThat(stats.luceneGen()).isEqualTo(7L);
        assertThat(stats.embeddedVectors()).isEqualTo(34_746L);
        assertThat(stats.coveredChunks()).isEqualTo(34_791L);
        assertThat(stats.failedDocuments()).isEqualTo(3L);
        assertThat(stats.unresolvedSkippedItems()).isEqualTo(5L);
        assertThat(stats.queryCount()).isEqualTo(42L);

        verify(chunks, never()).countActive();
        verify(documents, never()).count();
        verify(documents, never()).countByStatus(any());
        verify(skippedItems, never()).countUnresolved();
        verify(embeddings, never()).cachedCount();
        verify(embeddings, never()).coveredCount();
    }

    @Test
    void missingCoverageProducesAFractionalRatio() {
        when(chunks.countActive()).thenReturn(10L);
        when(embeddings.available()).thenReturn(true);
        when(embeddings.cachedCount()).thenReturn(6L);
        when(embeddings.coveredCount()).thenReturn(8L);

        StatsService.KbStats stats = service.stats();

        assertThat(stats.embeddedVectors()).isEqualTo(6L);
        assertThat(stats.coveredChunks()).isEqualTo(8L);
        assertThat(stats.embeddingCoverageRatio()).isEqualTo(0.8);
    }

    @Test
    void unavailableModelReportsZeroVectorsAndNoCoverage() {
        when(embeddings.available()).thenReturn(false);

        StatsService.KbStats stats = service.stats();

        assertThat(stats.embeddedVectors()).isZero();
        assertThat(stats.coveredChunks()).isZero();
        assertThat(stats.embeddingAvailable()).isFalse();
        assertThat(stats.embeddingCoverageRatio()).isZero();
    }

    @Test
    void indexFailureIsReportedAsMinusOneInsteadOfFailingStats() throws Exception {
        when(index.stats()).thenThrow(new IOException("index closed"));
        when(embeddings.available()).thenReturn(false);

        assertThat(service.stats().indexedChunks()).isEqualTo(-1L);
    }

    @Test
    void coverageRatioIsRoundedAndClamped() {
        assertThat(StatsService.coverageRatio(2, 3)).isEqualTo(0.6667);
        assertThat(StatsService.coverageRatio(10, 10)).isEqualTo(1.0);
        assertThat(StatsService.coverageRatio(12, 10)).isEqualTo(1.0);
        assertThat(StatsService.coverageRatio(0, 0)).isEqualTo(1.0);
    }

    @Test
    void emptyQueryLogProducesNullOnlineRatesAndPercentiles() {
        StatsService.OnlineMetrics online = service.stats().onlineMetrics();

        assertThat(online.queries()).isZero();
        assertThat(online.zeroHitRate()).isNull();
        assertThat(online.answerableRate()).isNull();
        assertThat(online.latencyP50Ms()).isNull();
        assertThat(online.latencyP95Ms()).isNull();
        assertThat(online.byProduct()).isEmpty();
    }

    @Test
    void nullVerdictsAreExcludedFromTheAnswerableDenominator() {
        when(queryLog.onlineQueryCounts())
                .thenReturn(new QueryLogRepository.OnlineQueryCounts(2, 1, 1, 0));
        when(queryLog.productQueryCounts()).thenReturn(List.of(
                new QueryLogRepository.ProductQueryCounts(null, 2, 1, 1, 0)));
        when(queryLog.latencySamples()).thenReturn(List.of(
                new QueryLogRepository.LatencySample(null, 10),
                new QueryLogRepository.LatencySample(null, 20)));

        StatsService.OnlineMetrics online = service.stats().onlineMetrics();

        assertThat(online.zeroHitRate()).isEqualTo(0.5);
        assertThat(online.answerableRate()).isEqualTo(0.0);
        assertThat(online.rowsWithVerdict()).isEqualTo(1);
        assertThat(online.latencyP50Ms()).isEqualTo(10);
        assertThat(online.latencyP95Ms()).isEqualTo(20);
        assertThat(online.byProduct()).singleElement().satisfies(product -> {
            assertThat(product.product()).isEqualTo("unscoped");
            assertThat(product.queries()).isEqualTo(2);
            assertThat(product.answerableRate()).isEqualTo(0.0);
        });
    }

    @Test
    void percentilesAndRatesAreComputedPerProduct() {
        when(queryLog.onlineQueryCounts())
                .thenReturn(new QueryLogRepository.OnlineQueryCounts(10, 2, 8, 6));
        when(queryLog.productQueryCounts()).thenReturn(List.of(
                new QueryLogRepository.ProductQueryCounts("db2", 6, 1, 5, 4),
                new QueryLogRepository.ProductQueryCounts("cics", 4, 1, 3, 2)));
        when(queryLog.latencySamples()).thenReturn(List.of(
                new QueryLogRepository.LatencySample("db2", 10),
                new QueryLogRepository.LatencySample("db2", 20),
                new QueryLogRepository.LatencySample("db2", 30),
                new QueryLogRepository.LatencySample("db2", 40),
                new QueryLogRepository.LatencySample("db2", 50),
                new QueryLogRepository.LatencySample("db2", 60),
                new QueryLogRepository.LatencySample("cics", 100),
                new QueryLogRepository.LatencySample("cics", 200),
                new QueryLogRepository.LatencySample("cics", 300),
                new QueryLogRepository.LatencySample("cics", 400)));

        StatsService.OnlineMetrics online = service.stats().onlineMetrics();

        assertThat(online.zeroHitRate()).isEqualTo(0.2);
        assertThat(online.answerableRate()).isEqualTo(0.75);
        assertThat(online.latencyP50Ms()).isEqualTo(50);
        assertThat(online.latencyP95Ms()).isEqualTo(400);
        assertThat(online.byProduct()).hasSize(2);
        StatsService.ProductMetrics cics = online.byProduct().get(0);
        assertThat(cics.product()).isEqualTo("cics");
        assertThat(cics.latencyP95Ms()).isEqualTo(400);
        StatsService.ProductMetrics db2 = online.byProduct().get(1);
        assertThat(db2.product()).isEqualTo("db2");
        assertThat(db2.zeroHitRate()).isEqualTo(0.1667);
        assertThat(db2.answerableRate()).isEqualTo(0.8);
        assertThat(db2.latencyP95Ms()).isEqualTo(60);
    }
}
