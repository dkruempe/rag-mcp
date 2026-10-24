package org.example.kb.index;

import java.io.IOException;
import java.util.List;

import org.example.kb.domain.IndexedChunk;
import org.example.kb.domain.SearchRequest;

/**
 * Search index port. Derby is the system of record; every implementation of this
 * interface must be rebuildable from {@link org.example.kb.store.ChunkRepository}.
 */
public interface SearchIndex extends AutoCloseable {

    void indexChunks(List<IndexedChunk> chunks) throws IOException;

    void deleteDocument(long docId) throws IOException;

    void commitAndRefresh() throws IOException;

    void refresh() throws IOException;

    SearchOutcome search(SearchRequest request) throws IOException;

    /**
     * @param queryVector precomputed query embedding; null or wrong dimension
     *                    degrades hybrid/vector to keyword
     */
    SearchOutcome search(SearchRequest request, float[] queryVector) throws IOException;

    IndexStats stats() throws IOException;

    void rebuild(BatchChunkSource source) throws IOException;

    @Override
    void close() throws IOException;

    record IndexStats(long chunkCount, int segments) {
    }
}
