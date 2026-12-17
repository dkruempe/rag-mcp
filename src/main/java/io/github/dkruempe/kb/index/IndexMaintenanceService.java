package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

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
    private static final int CATCH_UP_BATCH = 64;

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final IndexStateRepository indexState;
    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final KbMetrics metrics;
    private final IngestProgressTracker progress;

    public IndexMaintenanceService(DocumentRepository documents, ChunkRepository chunks,
            IndexStateRepository indexState, SearchIndex index, EmbeddingService embeddings,
            KbMetrics metrics, IngestProgressTracker progress) {
        this.documents = documents;
        this.chunks = chunks;
        this.indexState = indexState;
        this.index = index;
        this.embeddings = embeddings;
        this.metrics = metrics;
        this.progress = progress;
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
        long activeChunks = chunks.countActive();
        Long indexedCount = luceneChunkCount();
        if (indexedCount != null && indexedCount != activeChunks) {
            log.warn("Lucene index has {} chunks but Derby has {} active chunks; "
                    + "rebuilding the index before catch-up",
                    indexedCount < 0 ? "unreadable" : indexedCount, activeChunks);
            long rebuilt = rebuildInternal();
            return (int) Math.min(Integer.MAX_VALUE, rebuilt);
        }
        List<DocumentRecord> changed = documents.findChangedSince(state.derbyRev());
        long maxRev = state.derbyRev();
        int indexedChunks = 0;

        if (progress != null && progress.isRunning()) {
            long totalChunks = 0;
            for (DocumentRecord document : changed) {
                if (document.status() == DocumentStatus.ACTIVE) {
                    totalChunks += chunks.countByDocId(document.id());
                }
            }
            progress.phase(IngestProgressTracker.Phase.INDEX, "chunks", totalChunks,
                    "Embedding and indexing changed documents");
        }

        for (DocumentRecord document : changed) {
            maxRev = Math.max(maxRev, document.rev());
            if (document.status() == DocumentStatus.DELETED
                    || document.status() == DocumentStatus.DISABLED) {
                // DELETED documents are gone upstream; DISABLED ones stay in
                // Derby with their chunks so they can be re-enabled cheaply.
                // Both must disappear from Lucene immediately.
                index.deleteDocument(document.id());
            } else if (document.status() == DocumentStatus.ACTIVE) {
                // Chunk ids are database identities. A re-parse deletes and
                // re-inserts chunks, so remove the old Lucene documents first to
                // avoid orphaned chunks with stale ids.
                index.deleteDocument(document.id());
                List<IndexedChunk> indexed = chunks.findIndexableByDocId(document.id());
                for (int start = 0; start < indexed.size(); start += CATCH_UP_BATCH) {
                    int end = Math.min(indexed.size(), start + CATCH_UP_BATCH);
                    List<IndexedChunk> batch = indexed.subList(start, end);
                    index.indexChunks(embeddings.prepareForIndexing(batch));
                    if (progress != null && progress.isRunning()) {
                        progress.message(document.title());
                        progress.advance(batch.size());
                    }
                }
                indexedChunks += indexed.size();
            }
        }
        index.commitAndRefresh();
        long chunkCount = chunks.countActive();
        indexState.save(new IndexState(maxRev, state.luceneGen() + 1, chunkCount, Instant.now()));

        if (!changed.isEmpty()) {
            log.info("Index catch-up: {} documents, {} chunks, watermark {}",
                    changed.size(), indexedChunks, maxRev);
        }
        return indexedChunks;
    }

    /**
     * Current Lucene document count, {@code -1} when the index cannot be read,
     * or {@code null} when the index implementation supplies no statistics
     * (test doubles that predate {@link SearchIndex#stats()}).
     */
    private Long luceneChunkCount() {
        try {
            SearchIndex.IndexStats stats = index.stats();
            return stats == null ? null : stats.chunkCount();
        } catch (IOException | RuntimeException e) {
            log.warn("Lucene index statistics unavailable ({}); scheduling a full rebuild",
                    e.getMessage());
            return -1L;
        }
    }

    public synchronized long rebuild() throws IOException {
        return rebuildInternal();
    }

    private long rebuildInternal() throws IOException {
        long maxRev = documents.maxRev();
        long chunkCount = chunks.countActive();
        if (progress != null) {
            progress.begin(null, null, false, IngestProgressTracker.Phase.REBUILD,
                    "chunks", chunkCount, "Rebuilding the Lucene index");
        }
        try {
            index.rebuild(consumer -> {
                long after = 0;
                while (true) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IllegalStateException("Index rebuild cancelled");
                    }
                    List<IndexedChunk> batch = chunks.findIndexableAfter(after, REBUILD_BATCH);
                    if (batch.isEmpty()) {
                        return;
                    }
                    consumer.accept(embeddings.prepareForIndexing(batch));
                    after = batch.get(batch.size() - 1).chunkId();
                    if (progress != null) {
                        progress.message("Rebuilding the Lucene index");
                        progress.advance(batch.size());
                    }
                }
            });
        } catch (IOException | RuntimeException e) {
            if (progress != null) {
                progress.fail("Index rebuild failed: " + e.getMessage());
            }
            throw e;
        }
        IndexState state = indexState.load();
        indexState.save(new IndexState(maxRev, state.luceneGen() + 1, chunkCount, Instant.now()));
        pruneEmbeddingCache();
        if (progress != null) {
            progress.complete("Lucene index rebuilt");
        }
        return chunkCount;
    }

    /**
     * Best-effort removal of embedding rows whose chunk hash no longer exists.
     * Only for maintenance paths (rebuild, finished batch, doctor), never for the
     * per-document catch-up. {@link EmbeddingService#pruneOrphans()} already
     * swallows failures, so a prune problem cannot fail the calling mode.
     */
    public int pruneEmbeddingCache() {
        return embeddings.pruneOrphans();
    }
}
