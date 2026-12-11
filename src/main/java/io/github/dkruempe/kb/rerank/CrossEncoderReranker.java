package io.github.dkruempe.kb.rerank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxSelfTestState;
import io.github.dkruempe.kb.domain.SearchHit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Re-orders the final hybrid hits with a cross-encoder. Only the top-N results
 * are scored: the pair-wise model is precise but expensive, and the retrieval
 * order below the cut is already dominated by BM25/vector signals. Restricted to
 * IBM products and Spring Batch, where the section-level misses live; Spring
 * Boot pages keep their existing order.
 */
@Service
public class CrossEncoderReranker {

    private static final Logger log = LoggerFactory.getLogger(CrossEncoderReranker.class);

    static final String SELF_TEST_QUERY = "kb rerank self-test";
    static final String SELF_TEST_PASSAGE = "LOCK TABLE acquires an exclusive table lock.";

    private final CrossEncoderModel model;
    private final KbProperties.Rerank config;
    private volatile boolean failureLogged;
    /** Set after a failed self-test: keep retrieval order for this process. */
    private volatile boolean disabled;

    public CrossEncoderReranker(CrossEncoderModel model, KbProperties properties) {
        this.model = model;
        this.config = properties.getRerank();
    }

    public boolean available() {
        return !disabled && config.isEnabled() && model.available();
    }

    /** Model usability independent of the global enable switch. */
    public boolean modelAvailable() {
        return !disabled && model.available();
    }

    /**
     * Effective enable switch for one request: a product profile may enable or
     * disable the cross-encoder without touching the global config.
     */
    public boolean enabledFor(String product,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        if (!modelAvailable()) {
            return false;
        }
        if (effective != null && effective.profile().getCrossEncoderEnabled() != null) {
            return effective.profile().getCrossEncoderEnabled();
        }
        return isRerankProduct(product) && config.isEnabled();
    }

    /**
     * True when this product is configured for reranking and the model is
     * usable. Evaluation harnesses use it to refuse a contaminated baseline
     * instead of silently measuring an already-reranked order.
     */
    public boolean appliesTo(String product) {
        return appliesTo(product, null);
    }

    public boolean appliesTo(String product,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        return enabledFor(product, effective);
    }

    /**
     * Startup self-test: scores one fixed short pair through the real model.
     * A failure disables reranking for this process and is reported by health;
     * retrieval order is kept and startup is not aborted. Native crashes are
     * outside Java's control and are covered by the guardrails and crash logs.
     */
    public OnnxSelfTestState.Result warmUp() {
        return warmUp(false);
    }

    /**
     * @param force warm the model even when the global enable switch is off,
     *     because a product profile enables it
     */
    public OnnxSelfTestState.Result warmUp(boolean force) {
        if (!(force ? modelAvailable() : available())) {
            return OnnxSelfTestState.Result.skipped(
                    force ? "rerank model unavailable" : "rerank disabled or model unavailable");
        }
        long start = System.nanoTime();
        try {
            double[] scores = model.score(SELF_TEST_QUERY, List.of(SELF_TEST_PASSAGE));
            if (scores.length != 1 || !Double.isFinite(scores[0])) {
                throw new IllegalStateException("self-test returned "
                        + java.util.Arrays.toString(scores));
            }
            long ms = elapsedMillis(start);
            log.info("Rerank self-test passed in {} ms", ms);
            return OnnxSelfTestState.Result.passed(ms);
        } catch (RuntimeException | LinkageError e) {
            disabled = true;
            long ms = elapsedMillis(start);
            String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("Rerank self-test failed; keeping retrieval order: {}", detail, e);
            return OnnxSelfTestState.Result.failed(detail, ms);
        }
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    /**
     * Returns the same hits with the top-N prefix reordered by cross-encoder
     * score. The score of reranked hits becomes the sigmoid of the logit, so
     * clients see a bounded relevance value consistent with the new order.
     */
    public List<SearchHit> rerank(String query, String product, List<SearchHit> hits) {
        return rerank(query, product, hits, null);
    }

    public List<SearchHit> rerank(String query, String product, List<SearchHit> hits,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        if (hits.size() < 2 || !enabledFor(product, effective)) {
            return hits;
        }
        int configuredTopN = effective != null
                && effective.profile().getCrossEncoderTopN() != null
                ? effective.profile().getCrossEncoderTopN()
                : config.getTopN();
        int topN = Math.min(Math.max(1, configuredTopN), hits.size());
        List<String> passages = new ArrayList<>(topN);
        for (int i = 0; i < topN; i++) {
            SearchHit hit = hits.get(i);
            passages.add(passage(hit));
        }
        double[] scores;
        try {
            scores = model.score(query, passages);
        } catch (RuntimeException e) {
            logFailure(e);
            return hits;
        }
        if (scores.length != topN) {
            return hits;
        }

        List<Integer> order = new ArrayList<>(topN);
        for (int i = 0; i < topN; i++) {
            order.add(i);
        }
        order.sort(Comparator.<Integer>comparingDouble(i -> -scores[i]).thenComparingInt(i -> i));

        List<SearchHit> reranked = new ArrayList<>(hits.size());
        for (int index : order) {
            reranked.add(withScore(hits.get(index), sigmoid(scores[index])));
        }
        reranked.addAll(hits.subList(topN, hits.size()));
        return reranked;
    }

    private static String passage(SearchHit hit) {
        return RerankInputs.production(hit.title(), hit.headingPath());
    }

    private static SearchHit withScore(SearchHit hit, double score) {
        return new SearchHit(hit.chunkId(), hit.docId(), hit.title(), hit.uri(), hit.product(),
                hit.productVersion(), hit.sourceKind(), hit.licenseTag(), hit.lang(),
                hit.headingPath(), score, hit.snippet(), hit.lineStart(), hit.lineEnd(),
                hit.pageFrom(), hit.pageTo(), hit.keywordRank(), hit.vectorRank(),
                hit.chunkKind(), hit.sectionOrdinal(), hit.rawScore(), hit.scoreBoost(),
                hit.sourceLineStart(), hit.sourceLineEnd(), hit.tableRank());
    }

    /** Bounded display score; ordering uses the raw logit. */
    private static double sigmoid(double logit) {
        if (logit >= 0) {
            return 1.0 / (1.0 + Math.exp(-logit));
        }
        double exp = Math.exp(logit);
        return exp / (1.0 + exp);
    }

    private void logFailure(RuntimeException e) {
        if (!failureLogged) {
            failureLogged = true;
            log.warn("Cross-encoder rerank failed; keeping retrieval order: {}", e.getMessage());
        }
    }

    private boolean isRerankProduct(String product) {
        if (product == null || product.isBlank()) {
            return false;
        }
        String value = product.strip().toLowerCase(Locale.ROOT);
        for (String configured : config.getProducts()) {
            if (configured == null || configured.isBlank()) {
                continue;
            }
            String scope = configured.strip().toLowerCase(Locale.ROOT);
            if (scope.equals(value) || ("db2".equals(scope) && value.startsWith("db2-"))) {
                return true;
            }
        }
        return false;
    }
}
