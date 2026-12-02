package io.github.dkruempe.kb.rerank;

import java.util.List;

/**
 * Pairwise relevance model: scores how well a passage answers a query. Unlike
 * the bi-encoder used for retrieval, the query and passage are encoded together,
 * which is slower but much more precise for the final top-N reordering.
 */
public interface CrossEncoderModel extends AutoCloseable {

    /** Stable identifier for logs, e.g. {@code mmarco-mMiniLMv2-L12-H384-v1}. */
    String modelId();

    /** False when reranking is disabled or the model files are missing. */
    boolean available();

    /**
     * Returns one raw logit per passage, in input order. Higher means more
     * relevant. An empty array means the model could not score the batch.
     */
    double[] score(String query, List<String> passages);

    @Override
    void close();
}
