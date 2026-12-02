package io.github.dkruempe.kb.store;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.IndexedChunk;

public interface ChunkRepository {

    long insert(ChunkRecord chunk);

    void deleteByDocId(long docId);

    List<ChunkRecord> findByDocId(long docId);

    Optional<ChunkRecord> findById(long id);

    List<IndexedChunk> findIndexableByDocId(long docId);

    long countByDocId(long docId);

    /**
     * Line bounds of a document plus the number of chunks that overlap the given
     * range. Single aggregate query, no row bodies: the MCP line-selector
     * validation must not load every chunk text just to compute min/max.
     */
    LineBounds lineBounds(long docId, int from, int to);

    /** {@code minLine}/{@code maxLine} are 0 when the document has no chunks. */
    record LineBounds(int minLine, int maxLine, long overlappingChunks) {
    }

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

    /**
     * Pre-rendered presentation fragments for a result page, keyed by chunk id.
     * One query, no chunk bodies; chunks without a presentation are omitted.
     */
    default Map<Long, String> findPresentationsByIds(List<Long> chunkIds) {
        return Map.of();
    }

    long count();

    /** Chunks of ACTIVE documents, i.e. the rows the Lucene index must contain. */
    long countActive();

    /**
     * ACTIVE chunks grouped by kind. Used by {@code kb_stats}/{@code kb_health}
     * so table evidence can be distinguished from prose without loading text.
     */
    default java.util.Map<io.github.dkruempe.kb.domain.ChunkKind, Long> countByKind() {
        return java.util.Map.of();
    }
}
