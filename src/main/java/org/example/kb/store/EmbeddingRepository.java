package org.example.kb.store;

import java.util.Optional;

/** Deduplicated embedding cache keyed by chunk hash and model. */
public interface EmbeddingRepository {

    Optional<float[]> find(String chunkHash, String model);

    void save(String chunkHash, String model, float[] vector);

    long count(String model);

    /** Number of ACTIVE chunks that have a cached vector for this model. */
    long countCovered(String model);

    /** Cached rows of this model whose chunk hash no longer exists in {@code chunk}. */
    long countOrphans(String model);

    /**
     * Deletes cached vectors of this model whose chunk hash is no longer present
     * in the {@code chunk} table. Idempotent; rows of other models are untouched.
     *
     * <p>Only valid for body-vector models: heading vectors are keyed by heading
     * text and are never referenced by {@code chunk}.</p>
     */
    int deleteOrphans(String model);
}
