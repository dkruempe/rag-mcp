package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.util.List;

import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SearchRequest;

/**
 * Search index port. Derby is the system of record; every implementation of this
 * interface must be rebuildable from {@link io.github.dkruempe.kb.store.ChunkRepository}.
 */
public interface SearchIndex extends AutoCloseable {

    /**
     * Monotonic counter of the visible index state. Search-result caching uses
     * it to invalidate entries whenever a refresh publishes new documents.
     * Implementations that cannot publish changes return the default 0, which
     * is still a valid key (a test double never changes generation).
     */
    default long generation() {
        return 0L;
    }

    void indexChunks(List<IndexedChunk> chunks) throws IOException;

    void deleteDocument(long docId) throws IOException;

    void commitAndRefresh() throws IOException;

    void refresh() throws IOException;

    SearchOutcome search(SearchRequest request) throws IOException;

    /**
     * @param queryVector precomputed query embedding; null or wrong dimension
     *                    degrades hybrid/vector to keyword
     */
    SearchOutcome search(SearchRequest request, float[] queryVector) throws IOException;

    /**
     * Same as {@link #search(SearchRequest, float[])} plus the cheap
     * table-intent signal. Implementations that do not know the table branch
     * ignore it. Callers only use this overload when the branch is enabled and
     * the signal says lookup, so mocks that stub the two-arg form keep working.
     */
    default SearchOutcome search(SearchRequest request, float[] queryVector,
            io.github.dkruempe.kb.search.TableIntent.Decision tableIntent) throws IOException {
        return search(request, queryVector);
    }

    /**
     * Evaluation/optimizer variant: use an explicit effective profile instead
     * of the live resolver. The default keeps test doubles working.
     */
    default SearchOutcome search(SearchRequest request, float[] queryVector,
            io.github.dkruempe.kb.search.TableIntent.Decision tableIntent,
            io.github.dkruempe.kb.search.EffectiveProductProfile override)
            throws IOException {
        return search(request, queryVector, tableIntent);
    }

    IndexStats stats() throws IOException;

    /**
     * Document frequency of query tokens in the body field, used by the v2
     * answerability gate. Implementations that cannot answer cheaply return
     * {@link TermStats#UNAVAILABLE}; the gate then stays on v1.
     */
    default TermStats termStats(java.util.Collection<String> tokens) throws IOException {
        return TermStats.UNAVAILABLE;
    }

    /**
     * Per-product document frequency of query tokens: the evidence base for
     * product detection on unscoped queries. Every chunk carries exactly one
     * product, so the per-product counts of a token sum to its global
     * document frequency. Implementations without cheap access return
     * {@link ProductTermStats#UNAVAILABLE} and callers keep the unscoped path.
     */
    default ProductTermStats productTermStats(java.util.Collection<String> tokens)
            throws IOException {
        return ProductTermStats.UNAVAILABLE;
    }

    /**
     * Optional variant that also counts title/heading occurrences when
     * {@code includeHeading} is true. Implementations that cannot answer
     * cheaply fall back to the body-only statistics.
     */
    default ProductTermStats productTermStats(java.util.Collection<String> tokens,
            boolean includeHeading) throws IOException {
        return productTermStats(tokens);
    }

    /**
     * @param docCount          chunks in the index
     * @param productDocCount   product value to number of chunks, for every
     *                          product in the index
     * @param docFreqByProduct  folded token to {@code product -> document
     *                          frequency}; only the requested tokens are
     *                          present, a missing product means frequency 0
     * @param headingDfByProduct same shape, counted in title + heading_path;
     *                          empty when heading statistics were not requested
     */
    record ProductTermStats(int docCount, java.util.Map<String, Integer> productDocCount,
            java.util.Map<String, java.util.Map<String, Integer>> docFreqByProduct,
            java.util.Map<String, java.util.Map<String, Integer>> headingDfByProduct) {

        public static final ProductTermStats UNAVAILABLE =
                new ProductTermStats(0, java.util.Map.of(), java.util.Map.of(), java.util.Map.of());

        public ProductTermStats(int docCount, java.util.Map<String, Integer> productDocCount,
                java.util.Map<String, java.util.Map<String, Integer>> docFreqByProduct) {
            this(docCount, productDocCount, docFreqByProduct, java.util.Map.of());
        }

        public ProductTermStats {
            productDocCount = productDocCount == null
                    ? java.util.Map.of() : java.util.Map.copyOf(productDocCount);
            docFreqByProduct = docFreqByProduct == null
                    ? java.util.Map.of() : java.util.Map.copyOf(docFreqByProduct);
            headingDfByProduct = headingDfByProduct == null
                    ? java.util.Map.of() : java.util.Map.copyOf(headingDfByProduct);
        }

        public boolean available() {
            return docCount > 0 && !productDocCount.isEmpty() && !docFreqByProduct.isEmpty();
        }

        public boolean hasHeadingStats() {
            return !headingDfByProduct.isEmpty();
        }

        public int docs(String product) {
            return productDocCount.getOrDefault(product, 0);
        }

        /** Document frequency of {@code token} in {@code product}, 0 when unknown. */
        public int df(String product, String token) {
            java.util.Map<String, Integer> perProduct =
                    token == null ? null : docFreqByProduct.get(token);
            return perProduct == null ? 0 : perProduct.getOrDefault(product, 0);
        }

        /** Title/heading document frequency of {@code token}, 0 when unknown. */
        public int headingDf(String product, String token) {
            java.util.Map<String, Integer> perProduct =
                    token == null ? null : headingDfByProduct.get(token);
            return perProduct == null ? 0 : perProduct.getOrDefault(product, 0);
        }
    }

    /**
     * Sampled ANN self-recall: takes indexed chunk vectors, uses each as a KNN
     * query and counts how often the sampled chunk is among its own top-3
     * neighbours. Embedding coverage counts vectors; this measures whether the
     * approximate index can actually return them. Implementations without a
     * vector index return {@link AnnRecall#UNAVAILABLE}.
     *
     * @param samples number of vectors to probe; 0 disables the probe
     */
    default AnnRecall annSelfRecall(int samples) throws IOException {
        return AnnRecall.UNAVAILABLE;
    }

    /**
     * @param samples   completed probes (may be smaller than requested when the
     *                  time budget ended early or the index holds fewer vectors)
     * @param hits      probes whose own chunk was in its top-3
     * @param recall    {@code hits / samples}
     * @param ciLow     Wilson 95 % lower bound
     * @param ciHigh    Wilson 95 % upper bound
     * @param durationMs wall-clock time spent probing
     * @param status    {@code measured}, {@code disabled} (samples configured 0)
     *                  or {@code unavailable} (no vectors/implementation)
     */
    record AnnRecall(int samples, int hits, double recall, double ciLow, double ciHigh,
            long durationMs, String status) {

        public static final AnnRecall DISABLED =
                new AnnRecall(0, 0, 0.0, 0.0, 0.0, 0L, "disabled");
        public static final AnnRecall UNAVAILABLE =
                new AnnRecall(0, 0, 0.0, 0.0, 0.0, 0L, "unavailable");
        /** The caller did not ask for the probe; health/CLI still measure it. */
        public static final AnnRecall NOT_CHECKED =
                new AnnRecall(0, 0, 0.0, 0.0, 0.0, 0L, "not_checked");

        /** True when at least one vector was actually probed. */
        public boolean measured() {
            return samples > 0;
        }
    }

    /**
     * @param docCount documents (chunks) in the index
     * @param docFreq  token to number of documents containing it
     */
    record TermStats(int docCount, java.util.Map<String, Integer> docFreq) {

        public static final TermStats UNAVAILABLE = new TermStats(0, java.util.Map.of());

        public TermStats {
            docFreq = docFreq == null ? java.util.Map.of() : java.util.Map.copyOf(docFreq);
        }

        public boolean available() {
            return docCount > 0 && !docFreq.isEmpty();
        }

        /** Document frequency, 0 when the token does not occur. */
        public int df(String token) {
            Integer exact = docFreq.get(token);
            if (exact != null) {
                return exact;
            }
            // The map is keyed by the caller's token; the body analyzer folds
            // case, so a caller asking for the lower-case form still gets the
            // statistics of an upper-case query token.
            return docFreq.getOrDefault(token == null ? null
                    : token.toLowerCase(java.util.Locale.ROOT), 0);
        }
    }

    void rebuild(BatchChunkSource source) throws IOException;

    @Override
    void close() throws IOException;

    record IndexStats(long chunkCount, int segments) {
    }
}
