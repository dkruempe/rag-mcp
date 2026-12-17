package io.github.dkruempe.kb.index;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IndexMaintenanceServiceTest {

    @TempDir
    Path tempDir;

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final SearchIndex index = mock(SearchIndex.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final KbMetrics metrics = mock(KbMetrics.class);
    private final IngestProgressTracker progress = mock(IngestProgressTracker.class);
    private final IndexMaintenanceService service = new IndexMaintenanceService(documents,
            chunks, indexState, index, embeddings, metrics, progress);

    @Test
    void disabledAndDeletedDocumentsAreRemovedFromLucene() throws Exception {
        when(indexState.load()).thenReturn(IndexState.empty());
        when(documents.findChangedSince(0L)).thenReturn(List.of(
                document(1L, 2L, DocumentStatus.DISABLED),
                document(2L, 3L, DocumentStatus.DELETED),
                document(3L, 4L, DocumentStatus.ACTIVE)));
        when(chunks.countActive()).thenReturn(7L);

        service.catchUp();

        verify(index).deleteDocument(1L);
        verify(index).deleteDocument(2L);
        verify(index).deleteDocument(3L);
        verify(index, never()).indexChunks(any());
    }

    @Test
    void rebuildPrunesOrphanedEmbeddingsAfterASuccessfulRun() throws Exception {
        when(indexState.load()).thenReturn(IndexState.empty());
        when(chunks.findIndexableAfter(0L, 1000)).thenReturn(List.of());

        service.rebuild();

        verify(embeddings).pruneOrphans();
    }

    @Test
    void catchUpRebuildsAnEmptyLuceneIndexEvenWhenTheWatermarkMatchesDerby() throws Exception {
        long maxRev = 5L;
        IndexedChunk indexed = new IndexedChunk(7L, "hash-7", 1L, "https://example.test/1",
                "Title", "Manual > Head", "body text", "db2-luw", "11.5", "PDF_DIR", "APACHE2",
                "en", 0, 1, 2, null);
        when(indexState.load()).thenReturn(new IndexState(maxRev, 0L, 1L, Instant.now()));
        when(documents.maxRev()).thenReturn(maxRev);
        when(chunks.countActive()).thenReturn(1L);
        when(chunks.findIndexableAfter(0L, 1000)).thenReturn(List.of(indexed));
        when(chunks.findIndexableAfter(7L, 1000)).thenReturn(List.of());
        when(embeddings.prepareForIndexing(anyList())).thenAnswer(invocation ->
                invocation.getArgument(0));
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-empty-repair").toString());
        try (LuceneSearchIndex lucene = new LuceneSearchIndex(properties)) {
            IndexMaintenanceService repairService = new IndexMaintenanceService(documents, chunks,
                    indexState, lucene, embeddings, metrics, progress);

            assertThat(lucene.stats().chunkCount()).isZero();
            int indexedChunks = repairService.catchUp();

            assertThat(indexedChunks).isEqualTo(1);
            assertThat(lucene.stats().chunkCount()).isEqualTo(1);
            ArgumentCaptor<IndexState> saved = ArgumentCaptor.forClass(IndexState.class);
            verify(indexState).save(saved.capture());
            assertThat(saved.getValue().derbyRev()).isEqualTo(maxRev);
            assertThat(saved.getValue().chunkCount()).isEqualTo(1L);
            verify(documents, never()).findChangedSince(anyLong());
        }
    }

    private static DocumentRecord document(long id, long rev, DocumentStatus status) {
        Instant now = Instant.now();
        return new DocumentRecord(id, 1L, "doc-" + id, "file:/docs/" + id, "Doc " + id,
                "db2", "11.5", "en", "application/pdf", "COMPANY_INTERNAL", "hash",
                null, null, null, rev, status, now, now);
    }
}
