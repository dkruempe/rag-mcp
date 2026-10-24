package org.example.kb.store;

import java.util.List;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.IndexedChunk;

public interface ChunkRepository {

    long insert(ChunkRecord chunk);

    void deleteByDocId(long docId);

    List<ChunkRecord> findByDocId(long docId);

    List<IndexedChunk> findIndexableByDocId(long docId);

    List<IndexedChunk> findIndexableAfter(long afterChunkId, int limit);

    long count();
}
