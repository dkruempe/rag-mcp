package org.example.kb.store;

import java.util.Optional;

/** Deduplicated embedding cache keyed by chunk hash and model. */
public interface EmbeddingRepository {

    Optional<float[]> find(String chunkHash, String model);

    void save(String chunkHash, String model, float[] vector);

    long count(String model);

    /** Number of ACTIVE chunks that have a cached vector for this model. */
    long countCovered(String model);
}
