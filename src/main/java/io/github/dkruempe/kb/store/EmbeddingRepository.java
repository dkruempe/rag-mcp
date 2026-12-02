package io.github.dkruempe.kb.store;

import java.util.Optional;

/** Deduplicated embedding cache keyed by chunk hash and model. */
public interface EmbeddingRepository {

    Optional<float[]> find(String chunkHash, String model);

    void save(String chunkHash, String model, float[] vector);

    long count(String model);

    /**
     * Vector, coverage and orphan counts for one model. One statement keeps the
     * three overview numbers consistent with each other and avoids three Derby
     * round trips.
     */
    Coverage coverage(String model);

    /** Number of ACTIVE chunks that have a cached vector for this model. */
    long countCovered(String model);

    /** Cached rows of this model whose chunk hash no longer exists in {@code chunk}. */
    long countOrphans(String model);

    /** @param vectors cached rows for the model, {@code covered} active chunks with
     *                 a vector, {@code orphans} cached rows whose chunk is gone */
    record Coverage(long vectors, long covered, long orphans) {
    }

    /**
     * Deletes cached vectors of this model whose chunk hash is no longer present
     * in the {@code chunk} table. Idempotent; rows of other models are untouched.
     *
     * <p>Only valid for body-vector models: heading vectors are keyed by heading
     * text and are never referenced by {@code chunk}.</p>
     */
    int deleteOrphans(String model);
}
