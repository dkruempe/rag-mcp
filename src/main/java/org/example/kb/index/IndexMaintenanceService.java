package org.example.kb.index;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.IndexState;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.ops.KbMetrics;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reconciles Derby -> Lucene using the monotonic document revision as watermark.
 * Safe to run at startup, after a batch job, or manually: all operations are
 * idempotent upserts/deletes.
 */
@Service
public class IndexMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(IndexMaintenanceService.class);
    private static final int REBUILD_BATCH = 1000;

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final IndexStateRepository indexState;
    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final KbMetrics metrics;

    public IndexMaintenanceService(DocumentRepository documents, ChunkRepository chunks,
            IndexStateRepository indexState, SearchIndex index, EmbeddingService embeddings,
            KbMetrics metrics) {
        this.documents = documents;
        this.chunks = chunks;
        this.indexState = indexState;
        this.index = index;
        this.embeddings = embeddings;
        this.metrics = metrics;
    }

    public synchronized int catchUp() throws IOException {
        long start = System.nanoTime();
        try {
            int indexedChunks = catchUpInternal();
            metrics.indexCatchUp("ok", System.nanoTime() - start, indexedChunks);
            return indexedChunks;
        } catch (IOException | RuntimeException e) {
            metrics.indexCatchUp("error", System.nanoTime() - start, 0);
            throw e;
        }
    }

    private int catchUpInternal() throws IOException {
        IndexState state = indexState.load();
        List<DocumentRecord> changed = documents.findChangedSince(state.derbyRev());
        long maxRev = state.derbyRev();
        int indexedChunks = 0;

        for (DocumentRecord document : changed) {
            maxRev = Math.max(maxRev, document.rev());
            if (document.status() == DocumentStatus.DELETED) {
                index.deleteDocument(document.id());
            } else if (document.status() == DocumentStatus.ACTIVE) {
                // Chunk ids are database identities. A re-parse deletes and
                // re-inserts chunks, so remove the old Lucene documents first to
                // avoid orphaned chunks with stale ids.
                index.deleteDocument(document.id());
                List<IndexedChunk> indexed = chunks.findIndexableByDocId(document.id());
                index.indexChunks(embeddings.prepareForIndexing(indexed));
                indexedChunks += indexed.size();
            }
        }
        index.commitAndRefresh();
        long chunkCount = chunks.count();
        indexState.save(new IndexState(maxRev, state.luceneGen() + 1, chunkCount, Instant.now()));

        if (!changed.isEmpty()) {
            log.info("Index catch-up: {} documents, {} chunks, watermark {}",
                    changed.size(), indexedChunks, maxRev);
        }
        return indexedChunks;
    }

    public synchronized long rebuild() throws IOException {
        long maxRev = documents.maxRev();
        long chunkCount = chunks.count();
        index.rebuild(consumer -> {
            long after = 0;
            while (true) {
                List<IndexedChunk> batch = chunks.findIndexableAfter(after, REBUILD_BATCH);
                if (batch.isEmpty()) {
                    return;
                }
                consumer.accept(embeddings.prepareForIndexing(batch));
                after = batch.get(batch.size() - 1).chunkId();
            }
        });
        IndexState state = indexState.load();
        indexState.save(new IndexState(maxRev, state.luceneGen() + 1, chunkCount, Instant.now()));
        return chunkCount;
    }
}
