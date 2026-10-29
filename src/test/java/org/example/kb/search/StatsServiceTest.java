package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.IndexState;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceSummary;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.example.kb.store.QueryLogRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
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
        when(embeddings.modelId()).thenReturn("multilingual-e5-small");
        when(sources.findAllSummaries()).thenReturn(List.of(
                new SourceSummary(1L, SourceKind.IBM_DOCS, "ibm-db2", null, "IBM_COPYRIGHT",
                        true, null, 178L)));
        when(documents.attachVersions(any())).thenAnswer(invocation -> invocation.getArgument(0));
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
}
