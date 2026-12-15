package io.github.dkruempe.kb.rerank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxSelfTestState;
import io.github.dkruempe.kb.domain.SearchHit;
import org.junit.jupiter.api.Test;

class CrossEncoderRerankerTest {

    private static final String IBM = "db2";

    @Test
    void reordersTheTopNAndKeepsTheRest() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        properties.getRerank().setProducts(List.of("db2"));
        properties.getRerank().setTopN(3);
        FakeModel model = new FakeModel(new double[] {0.1, 3.0, -1.0});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L), hit(3L, 3L), hit(4L, 4L));
        List<SearchHit> result = reranker.rerank("lock table", IBM, hits);

        assertThat(result).extracting(SearchHit::chunkId).containsExactly(2L, 1L, 3L, 4L);
        assertThat(result.get(0).score()).isGreaterThan(result.get(1).score());
        assertThat(result.get(3).score()).isEqualTo(hits.get(3).score());
    }

    @Test
    void disabledFeatureSkipsEvenWhenTheModelIsAvailable() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(false);
        properties.getRerank().setProducts(List.of("db2"));
        FakeModel model = new FakeModel(new double[] {3.0, 0.1});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        List<SearchHit> result = reranker.rerank("lock table", "db2", hits);

        assertThat(result).isSameAs(hits);
        assertThat(model.calls).isZero();
    }

    @Test
    void skipsProductsOutsideTheConfiguredScope() {
        KbProperties properties = new KbProperties();
        FakeModel model = new FakeModel(new double[] {3.0, 0.1});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        List<SearchHit> result = reranker.rerank("lock table", "db2", hits);

        assertThat(result).isSameAs(hits);
        assertThat(model.calls).isZero();
    }

    @Test
    void reranksSpringBatchTopN() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        properties.getRerank().setTopN(2);
        FakeModel model = new FakeModel(new double[] {0.2, 2.0});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L, "spring-batch"),
                hit(2L, 2L, "spring-batch"));
        List<SearchHit> result = reranker.rerank("chunk processing", "spring-batch", hits);

        assertThat(result).extracting(SearchHit::chunkId).containsExactly(2L, 1L);
        assertThat(model.calls).isEqualTo(1);
    }

    @Test
    void productProfileEnablesTheRerankWhenGloballyDisabled() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(false);
        FakeModel model = new FakeModel(new double[] {0.1, 3.0});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);
        io.github.dkruempe.kb.search.EffectiveProductProfile profile = effective(true, 2);

        List<SearchHit> result = reranker.rerank("lock table", "db2",
                List.of(hit(1L, 1L), hit(2L, 2L)), profile);

        assertThat(result).extracting(SearchHit::chunkId).containsExactly(2L, 1L);
        assertThat(model.calls).isEqualTo(1);
    }

    @Test
    void productProfileDisablesAndOverridesTheTopN() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        properties.getRerank().setProducts(List.of("db2"));
        properties.getRerank().setTopN(3);
        FakeModel model = new FakeModel(new double[] {3.0, 0.1, 2.0});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);
        io.github.dkruempe.kb.search.EffectiveProductProfile disabled = effective(false, 2);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L), hit(3L, 3L));
        assertThat(reranker.rerank("lock table", "db2", hits, disabled)).isSameAs(hits);

        FakeModel model2 = new FakeModel(new double[] {0.1, 3.0});
        CrossEncoderReranker reranker2 = new CrossEncoderReranker(model2, properties);
        io.github.dkruempe.kb.search.EffectiveProductProfile topN = effective(true, 2);
        List<SearchHit> result = reranker2.rerank("lock table", "db2", hits, topN);
        // Profile topN=2 reorders only the first two; chunk 3 stays last.
        assertThat(result).extracting(SearchHit::chunkId).containsExactly(2L, 1L, 3L);
    }

    @Test
    void keepsSourceLineLocatorsWhenReordering() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        properties.getRerank().setProducts(List.of("spring-batch"));
        properties.getRerank().setTopN(2);
        CrossEncoderReranker reranker = new CrossEncoderReranker(
                new FakeModel(new double[] {0.1, 3.0}), properties);
        SearchHit first = new SearchHit(1L, 1L, "Spring Batch", "https://example.test/a",
                "spring-batch", "6.0", "GIT_REPO", "APACHE2", "en", "Chunk", 0.05,
                "chunk", 10, 20, null, null, null, null, "prose", 0, 0.05, 1.0, 100, 110);
        SearchHit second = new SearchHit(2L, 2L, "Spring Batch", "https://example.test/b",
                "spring-batch", "6.0", "GIT_REPO", "APACHE2", "en", "Reader", 0.04,
                "reader", 30, 40, null, null, null, null, "prose", 1, 0.04, 1.0, 200, 210);

        List<SearchHit> result = reranker.rerank("chunk", "spring-batch",
                List.of(first, second));

        assertThat(result).extracting(SearchHit::sourceLineStart)
                .containsExactly(200, 100);
        assertThat(result).extracting(SearchHit::sourceLineEnd)
                .containsExactly(210, 110);
    }

    @Test
    void leavesSpringResultsUntouched() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        FakeModel model = new FakeModel(new double[] {9.0, 1.0});
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        assertThat(reranker.rerank("profiles", "spring-boot", hits)).isSameAs(hits);
        assertThat(model.calls).isZero();
    }

    @Test
    void leavesResultsUntouchedWhenModelIsMissing() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        FakeModel model = new FakeModel(new double[] {1.0, 2.0});
        model.available = false;
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        assertThat(reranker.rerank("lock table", IBM, hits)).isSameAs(hits);
    }

    @Test
    void leavesResultsUntouchedWhenScoringFails() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        FakeModel model = new FakeModel(new double[0]);
        CrossEncoderReranker reranker = new CrossEncoderReranker(model, properties);

        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        assertThat(reranker.rerank("lock table", IBM, hits)).isSameAs(hits);
    }

    @Test
    void passedSelfTestKeepsRerankingEnabled() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        CrossEncoderReranker reranker = new CrossEncoderReranker(
                new FakeModel(new double[] {1.5}), properties);

        OnnxSelfTestState.Result result = reranker.warmUp();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.PASSED);
        assertThat(reranker.available()).isTrue();
    }

    @Test
    void failedSelfTestDisablesRerankingAndKeepsRetrievalOrder() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        CrossEncoderReranker reranker = new CrossEncoderReranker(
                new FakeModel(new double[0]), properties);

        OnnxSelfTestState.Result result = reranker.warmUp();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.FAILED);
        assertThat(reranker.available()).isFalse();
        List<SearchHit> hits = List.of(hit(1L, 1L), hit(2L, 2L));
        assertThat(reranker.rerank("lock table", IBM, hits)).isSameAs(hits);
    }

    @Test
    void selfTestIsSkippedWhenRerankingIsDisabled() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(false);
        CrossEncoderReranker reranker = new CrossEncoderReranker(
                new FakeModel(new double[] {1.0}), properties);

        OnnxSelfTestState.Result result = reranker.warmUp();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.SKIPPED);
    }

    private static io.github.dkruempe.kb.search.EffectiveProductProfile effective(
            boolean enabled, int topN) {
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setCrossEncoderEnabled(enabled);
        profile.setCrossEncoderTopN(topN);
        return new io.github.dkruempe.kb.search.EffectiveProductProfile("db2", null, "db2",
                profile);
    }

    private static SearchHit hit(long chunkId, long docId) {
        return hit(chunkId, docId, IBM);
    }

    private static SearchHit hit(long chunkId, long docId, String product) {
        return new SearchHit(chunkId, docId, "LOCK TABLE", "https://example.test/lock", product,
                "11.5", "IBM_DOCS", "IBM_INTERNAL", "en",
                "IBM Db2 V11.5 > SQL Reference > LOCK TABLE", 0.05,
                "LOCK TABLE acquires an exclusive lock", 10, 20);
    }

    private static final class FakeModel implements CrossEncoderModel {
        private final double[] scores;
        private boolean available = true;
        private int calls;

        private FakeModel(double[] scores) {
            this.scores = scores;
        }

        @Override
        public String modelId() {
            return "fake";
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public double[] score(String query, List<String> passages) {
            calls++;
            if (scores.length != passages.size()) {
                return new double[0];
            }
            return scores;
        }

        @Override
        public void close() {
        }
    }
}
