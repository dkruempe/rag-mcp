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

    /**
     * Document frequency of query tokens in the body field, used by the v2
     * answerability gate. Implementations that cannot answer cheaply return
     * {@link TermStats#UNAVAILABLE}; the gate then stays on v1.
     */
    default TermStats termStats(java.util.Collection<String> tokens) throws IOException {
        return TermStats.UNAVAILABLE;
    }

    /**
     * @param docCount documents (chunks) in the index
     * @param docFreq  token to number of documents containing it
     */
    record TermStats(int docCount, java.util.Map<String, Integer> docFreq) {

        public static final TermStats UNAVAILABLE = new TermStats(0, java.util.Map.of());

        public TermStats {
            docFreq = docFreq == null ? java.util.Map.of() : java.util.Map.copyOf(docFreq);
        }

        public boolean available() {
            return docCount > 0 && !docFreq.isEmpty();
        }

        /** Document frequency, 0 when the token does not occur. */
        public int df(String token) {
            return docFreq.getOrDefault(token, 0);
        }
    }

    void rebuild(BatchChunkSource source) throws IOException;

    @Override
    void close() throws IOException;

    record IndexStats(long chunkCount, int segments) {
    }
}
