package io.github.dkruempe.kb.embed;

import java.util.List;

/**
 * Text embedding port. Implementations must return L2-normalized vectors so
 * that cosine similarity and dot product agree.
 */
public interface EmbeddingModel extends AutoCloseable {

    /** Stable cache key, e.g. {@code multilingual-e5-small}. */
    String modelId();

    int dimension();

    /** False when embeddings are disabled or model files are missing. */
    boolean available();

    float[] embedQuery(String text);

    List<float[]> embedPassages(List<String> texts);

    @Override
    void close();
}
