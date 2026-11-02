package org.example.kb.rerank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchHit;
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

    private final CrossEncoderModel model;
    private final KbProperties.Rerank config;
    private volatile boolean failureLogged;

    public CrossEncoderReranker(CrossEncoderModel model, KbProperties properties) {
        this.model = model;
        this.config = properties.getRerank();
    }

    public boolean available() {
        return config.isEnabled() && model.available();
    }

    /**
     * True when this product is configured for reranking and the model is
     * usable. Evaluation harnesses use it to refuse a contaminated baseline
     * instead of silently measuring an already-reranked order.
     */
    public boolean appliesTo(String product) {
        return isRerankProduct(product) && available();
    }

    public void warmUp() {
        if (!available()) {
            return;
        }
        try {
            model.score("warmup", List.of("warmup passage"));
        } catch (RuntimeException e) {
            log.warn("Rerank warmup failed: {}", e.getMessage());
        }
    }

    /**
     * Returns the same hits with the top-N prefix reordered by cross-encoder
     * score. The score of reranked hits becomes the sigmoid of the logit, so
     * clients see a bounded relevance value consistent with the new order.
     */
    public List<SearchHit> rerank(String query, String product, List<SearchHit> hits) {
        if (hits.size() < 2 || !isRerankProduct(product) || !available()) {
            return hits;
        }
        int topN = Math.min(Math.max(1, config.getTopN()), hits.size());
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
                hit.sourceLineStart(), hit.sourceLineEnd());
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
