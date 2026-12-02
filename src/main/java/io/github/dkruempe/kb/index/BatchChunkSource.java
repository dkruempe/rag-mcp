package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.util.List;

import io.github.dkruempe.kb.domain.IndexedChunk;

/**
 * Pull-based source for a full index rebuild. The index never depends on JDBC
 * directly, which keeps Derby and Lucene decoupled.
 */
@FunctionalInterface
public interface BatchChunkSource {

    void forEachBatch(ChunkBatchConsumer consumer) throws IOException;

    @FunctionalInterface
    interface ChunkBatchConsumer {
        void accept(List<IndexedChunk> chunks) throws IOException;
    }
}
