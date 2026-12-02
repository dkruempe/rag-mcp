package io.github.dkruempe.kb.domain;

import java.time.Instant;

public record IndexState(long derbyRev, long luceneGen, long chunkCount, Instant updatedAt) {
    public static IndexState empty() {
        return new IndexState(0L, 0L, 0L, Instant.EPOCH);
    }
}
