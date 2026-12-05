package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.ingest.schedule.IngestScheduleState;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.jdbc.core.JdbcTemplate;

class KbHealthIndicatorTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SearchIndex index = mock(SearchIndex.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);

    private KbHealthIndicator healthIndicator;

    @BeforeEach
    void setUp() throws Exception {
        healthIndicator = new KbHealthIndicator(new RuntimeStatusService(
                jdbc, index, indexState, chunks, documents, skippedItems, embeddings,
                new KbProperties(), new OnnxSelfTestState(), new IngestScheduleState(),
                mock(JobExplorer.class)));
        when(index.annSelfRecall(anyInt())).thenReturn(SearchIndex.AnnRecall.DISABLED);
    }

    @Test
    void reportsUpWhenDerbyAndLuceneAgree() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(7L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(10L, 1));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("UP");
        assertThat(health.getDetails()).containsEntry("chunks", 10L)
                .containsEntry("indexed_chunks", 10L)
                .containsEntry("derby_rev", 7L)
                .containsEntry("max_document_rev", 7L)
                .containsEntry("failed_documents", 0L)
                .containsEntry("unresolved_skipped_items", 0L)
                .containsEntry("reasons", java.util.List.of());
    }

    @Test
    void reportsDegradedWhenChunkCountsDiffer() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(7L, 3L, 9L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(9L, 1));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DEGRADED");
        assertThat(health.getDetails()).containsEntry("index_lag", true);
        assertThat((java.util.List<?>) health.getDetails().get("reasons"))
                .anySatisfy(reason -> assertThat(reason.toString()).contains("Chunk counts differ"));
    }

    @Test
    void reportsDegradedWhenLuceneIsBehindDerbyRevision() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(6L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(8L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(10L, 1));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DEGRADED");
        assertThat(health.getDetails()).containsEntry("index_lag", true);
        assertThat((java.util.List<?>) health.getDetails().get("reasons"))
                .anySatisfy(reason -> assertThat(reason.toString()).contains("behind Derby"));
    }

    @Test
    void reportsDegradedWhenFailedDocumentsOrSkippedItemsNeedAttention() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(7L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(documents.countByStatus(DocumentStatus.FAILED)).thenReturn(2L);
        when(skippedItems.countUnresolved()).thenReturn(3L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(10L, 1));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DEGRADED");
        assertThat(health.getDetails())
                .containsEntry("failed_documents", 2L)
                .containsEntry("unresolved_skipped_items", 3L);
        assertThat((java.util.List<?>) health.getDetails().get("reasons"))
                .anySatisfy(reason -> assertThat(reason.toString())
                        .contains("2 failed documents / 3 skipped items need attention"));
        assertThat(health.getDetails().get("next_step").toString()).contains("--kb.mode=retry-failed");
    }

    @Test
    void reportsBothIndexLagAndFailureReasons() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(6L, 3L, 9L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(8L);
        when(documents.count()).thenReturn(2L);
        when(documents.countByStatus(DocumentStatus.FAILED)).thenReturn(1L);
        when(skippedItems.countUnresolved()).thenReturn(0L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(9L, 1));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DEGRADED");
        assertThat(health.getDetails()).containsEntry("index_lag", true);
        assertThat((java.util.List<?>) health.getDetails().get("reasons"))
                .anySatisfy(reason -> assertThat(reason.toString()).contains("Chunk counts differ"))
                .anySatisfy(reason -> assertThat(reason.toString()).contains("need attention"));
        assertThat(health.getDetails().get("next_step").toString())
                .contains("--kb.mode=rebuild-index")
                .contains("--kb.mode=retry-failed");
    }

    @Test
    void reportsDownWhenDerbyIsUnreachable() {
        when(jdbc.queryForObject("VALUES 1", Integer.class))
                .thenThrow(new IllegalStateException("XSDB6"));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DOWN");
        assertThat(health.getDetails()).containsEntry("derby", "unreachable");
    }

    @Test
    void reportsDownWhenLuceneIsUnreachable() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(new IndexState(7L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenThrow(new IOException("index closed"));

        Health health = healthIndicator.health();

        assertThat(health.getStatus().getCode()).isEqualTo("DOWN");
        assertThat(health.getDetails()).containsEntry("lucene", "unreachable")
                .containsEntry("failed_documents", 0L)
                .containsEntry("unresolved_skipped_items", 0L);
    }
}
