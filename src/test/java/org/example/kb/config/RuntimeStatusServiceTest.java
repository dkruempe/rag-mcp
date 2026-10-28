package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.example.kb.domain.IndexState;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.example.kb.store.SkippedItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Embedding-cache consistency of the runtime status: missing coverage of active chunks
 * is actionable index lag, stale cache rows left behind by re-chunking are informational
 * only, and unavailable embeddings are reported as zero without degrading the status.
 */
class RuntimeStatusServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SearchIndex index = mock(SearchIndex.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);

    private RuntimeStatusService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new RuntimeStatusService(
                jdbc, index, indexState, chunks, documents, skippedItems, embeddings);
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(
                new IndexState(7L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(10L, 1));
        when(embeddings.modelId()).thenReturn("multilingual-e5-small");
    }

    @Test
    void reportsReadyWhenEmbeddingCacheCoversActiveChunks() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.cachedCount()).thenReturn(10L);
        when(embeddings.coveredCount()).thenReturn(10L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_chunks", 10L)
                .containsEntry("embedded_coverage", 10L)
                .containsEntry("orphaned_embeddings", 0L)
                .containsEntry("embedding_model", "multilingual-e5-small")
                .doesNotContainKey("embedding_lag");
    }

    @Test
    void missingCoverageDegradesAndCountsAsIndexLag() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.cachedCount()).thenReturn(8L);
        when(embeddings.coveredCount()).thenReturn(8L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.DEGRADED);
        assertThat(status.reasons())
                .containsExactly("Embedding cache is incomplete: covered=8, chunks=10");
        assertThat(status.details())
                .containsEntry("embedding_lag", true)
                .containsEntry("embedded_chunks", 8L)
                .containsEntry("embedded_coverage", 8L);
        assertThat(status.nextStep()).contains("--kb.mode=rebuild-index");
    }

    @Test
    void staleCacheRowsAreInformationalAndKeepStatusReady() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.cachedCount()).thenReturn(98_000L);
        when(embeddings.coveredCount()).thenReturn(10L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_chunks", 98_000L)
                .containsEntry("embedded_coverage", 10L)
                .containsEntry("orphaned_embeddings", 97_990L)
                .doesNotContainKey("embedding_lag");
    }

    @Test
    void unavailableEmbeddingsReportZeroWithoutReason() {
        when(embeddings.available()).thenReturn(false);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_chunks", 0L)
                .containsEntry("embedded_coverage", 0L)
                .containsEntry("orphaned_embeddings", 0L);
    }
}
