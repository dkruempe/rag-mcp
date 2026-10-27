package org.example.kb.store;

import java.util.List;
import java.util.Optional;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.IndexedChunk;

public interface ChunkRepository {

    long insert(ChunkRecord chunk);

    void deleteByDocId(long docId);

    List<ChunkRecord> findByDocId(long docId);

    Optional<ChunkRecord> findById(long id);

    List<IndexedChunk> findIndexableByDocId(long docId);

    long countByDocId(long docId);

    /**
     * Highest page number recorded for a document, i.e.
     * {@code MAX(COALESCE(page_to, page_from))}, or {@code null} when the
     * document has no page metadata. The PDF viewer uses this to bound page
     * navigation without loading every chunk.
     */
    default Integer maxPageByDocId(long docId) {
        return null;
    }

    List<IndexedChunk> findIndexableAfter(long afterChunkId, int limit);

    long count();

    /** Chunks of ACTIVE documents, i.e. the rows the Lucene index must contain. */
    long countActive();
}
