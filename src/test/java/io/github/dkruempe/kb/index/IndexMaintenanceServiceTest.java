package org.example.kb.index;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.IndexState;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.ops.KbMetrics;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IndexMaintenanceServiceTest {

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

    private static DocumentRecord document(long id, long rev, DocumentStatus status) {
        Instant now = Instant.now();
        return new DocumentRecord(id, 1L, "doc-" + id, "file:/docs/" + id, "Doc " + id,
                "db2", "11.5", "en", "application/pdf", "COMPANY_INTERNAL", "hash",
                null, null, null, rev, status, now, now);
    }
}
