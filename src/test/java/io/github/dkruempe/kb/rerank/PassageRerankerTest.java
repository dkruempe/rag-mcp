package io.github.dkruempe.kb.rerank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;

class PassageRerankerTest {

    private final PassageReranker reranker = new PassageReranker(
            mock(ChunkRepository.class), mock(CrossEncoderModel.class), new KbProperties());

    @Test
    void productProfileEnablesOrDisablesTheCascade() {
        KbProperties properties = properties(0.1);
        properties.getSearch().getPassageRerank().setProducts(List.of("spring-batch"));
        PassageReranker configured = reranker(properties);

        KbProperties.ProductProfile enabled = new KbProperties.ProductProfile();
        enabled.setPassageRerankEnabled(true);
        KbProperties.ProductProfile disabled = new KbProperties.ProductProfile();
        disabled.setPassageRerankEnabled(false);

        assertThat(configured.appliesTo("db2",
                new io.github.dkruempe.kb.search.EffectiveProductProfile("db2", null, "db2",
                        enabled))).isTrue();
        assertThat(configured.appliesTo("spring-batch",
                new io.github.dkruempe.kb.search.EffectiveProductProfile("spring-batch", null,
                        "spring-batch", disabled))).isFalse();
        assertThat(configured.appliesTo("spring-batch")).isTrue();
        assertThat(configured.appliesTo("db2")).isFalse();
    }

    @Test
    void defaultMarginKeepsTheAlwaysRerankBehaviour() {
        assertThat(reranker.shouldRerank(List.of(hit(1L, 10.0), hit(2L, 1.0)))).isTrue();
    }

    @Test
    void smallMarginTriggersRerank() {
        KbProperties properties = properties(0.05);
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(hit(1L, 1.0), hit(2L, 0.97)))).isTrue();
    }

    @Test
    void marginEqualToTheThresholdTriggersRerank() {
        PassageReranker configured = reranker(properties(0.1));

        assertThat(configured.shouldRerank(List.of(hit(1L, 10.0), hit(2L, 9.0)))).isTrue();
    }

    @Test
    void largeMarginSkipsRerank() {
        PassageReranker configured = reranker(properties(0.05));

        assertThat(configured.shouldRerank(List.of(hit(1L, 1.0), hit(2L, 0.5)))).isFalse();
    }

    @Test
    void zeroAndNegativeThresholdsAlwaysRerank() {
        assertThat(reranker(properties(0.0)).shouldRerank(List.of(hit(1L, 10.0), hit(2L, 1.0))))
                .isTrue();
        assertThat(reranker(properties(-1.0)).shouldRerank(List.of(hit(1L, 10.0), hit(2L, 1.0))))
                .isTrue();
    }

    @Test
    void fewerHitsThanMinHitsAlwaysRerank() {
        KbProperties properties = properties(0.01);
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(hit(1L, 10.0)))).isTrue();

        properties.getSearch().getPassageRerank().setMinHits(3);
        assertThat(configured.shouldRerank(List.of(hit(1L, 10.0), hit(2L, 1.0)))).isTrue();
    }

    @Test
    void emptyHitsAlwaysRerank() {
        assertThat(reranker(properties(0.01)).shouldRerank(List.of())).isTrue();
    }

    @Test
    void zeroTopScoreAlwaysReranks() {
        assertThat(reranker(properties(0.01)).shouldRerank(List.of(hit(1L, 0.0), hit(2L, 0.0))))
                .isTrue();
    }

    @Test
    void alwaysModeIgnoresTheMarginAndTheHits() {
        KbProperties properties = properties(0.01);
        properties.getSearch().getPassageRerank().setTriggerMode("always");
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(hit(1L, 10.0), hit(2L, 1.0)))).isTrue();
        assertThat(configured.shouldRerank(List.of())).isTrue();
    }

    @Test
    void marginModeIgnoresBranchRanks() {
        // Both branches say rank 1, but the score margin decides in margin mode.
        KbProperties properties = properties(0.05);
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(hit(1L, 1.0, 1, 1), hit(2L, 0.5, 2, 2))))
                .isFalse();
    }

    @Test
    void disagreementTriggersWhenTheTop1MissesABranch() {
        KbProperties properties = disagreementProperties(5, 3);
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(
                hit(1L, 1.0, null, 1), hit(2L, 0.9, 2, 2), hit(3L, 0.8, 3, 3),
                hit(4L, 0.7, 4, 4), hit(5L, 0.6, 5, 5)))).isTrue();
        assertThat(configured.shouldRerank(List.of(
                hit(1L, 1.0, 1, null), hit(2L, 0.9, 2, 2), hit(3L, 0.8, 3, 3),
                hit(4L, 0.7, 4, 4), hit(5L, 0.6, 5, 5)))).isTrue();
    }

    @Test
    void disagreementTriggersOnALargeTop1RankGap() {
        PassageReranker configured = reranker(disagreementProperties(5, 3));

        assertThat(configured.shouldRerank(fullOverlap(5))).isTrue();
        assertThat(reranker(disagreementProperties(10, 3)).shouldRerank(fullOverlap(5)))
                .isFalse();
    }

    @Test
    void disagreementTriggersWhenTheTop5OverlapIsThin() {
        PassageReranker configured = reranker(disagreementProperties(10, 3));
        List<SearchHit> thin = List.of(
                hit(1L, 1.0, 1, 1), hit(2L, 0.9, 2, 2), hit(3L, 0.8, null, 3),
                hit(4L, 0.7, null, 4), hit(5L, 0.6, null, 5));

        assertThat(configured.shouldRerank(thin)).isTrue();
    }

    @Test
    void disagreementSkipsWhenTop1AndOverlapAgree() {
        PassageReranker configured = reranker(disagreementProperties(10, 3));

        assertThat(configured.shouldRerank(fullOverlap(5))).isFalse();
    }

    @Test
    void disagreementRespectsMinHits() {
        KbProperties properties = disagreementProperties(10, 3);
        properties.getSearch().getPassageRerank().setMinHits(6);
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(fullOverlap(5))).isTrue();
    }

    @Test
    void unknownTriggerModeFallsBackToMargin() {
        KbProperties properties = properties(0.05);
        properties.getSearch().getPassageRerank().setTriggerMode("bogus");
        PassageReranker configured = reranker(properties);

        assertThat(configured.shouldRerank(List.of(hit(1L, 1.0, 1, 1), hit(2L, 0.5, 2, 2))))
                .isFalse();
    }

    private static List<SearchHit> fullOverlap(int rankGap) {
        return List.of(
                hit(1L, 1.0, 1, 1 + rankGap), hit(2L, 0.9, 2, 2), hit(3L, 0.8, 3, 3),
                hit(4L, 0.7, 4, 4), hit(5L, 0.6, 5, 5));
    }

    private static KbProperties disagreementProperties(int rankGap, int minOverlap) {
        KbProperties properties = properties(0.01);
        properties.getSearch().getPassageRerank().setTriggerMode("disagreement");
        properties.getSearch().getPassageRerank().setDisagreementRankGap(rankGap);
        properties.getSearch().getPassageRerank().setDisagreementMinOverlap(minOverlap);
        return properties;
    }

    private static PassageReranker reranker(KbProperties properties) {
        return new PassageReranker(mock(ChunkRepository.class),
                mock(CrossEncoderModel.class), properties);
    }

    private static KbProperties properties(double triggerMargin) {
        KbProperties properties = new KbProperties();
        properties.getSearch().getPassageRerank().setTriggerMargin(triggerMargin);
        return properties;
    }

    private static SearchHit hit(long chunkId, double score) {
        return new SearchHit(chunkId, chunkId * 10, "Documentation", "uri", "db2", "11.5",
                "PUBLIC_WEB", "APACHE2", "en", "Manual > Documentation", score, "snippet",
                1, 2);
    }

    private static SearchHit hit(long chunkId, double score, Integer keywordRank,
            Integer vectorRank) {
        return new SearchHit(chunkId, chunkId * 10, "Documentation", "uri", "db2", "11.5",
                "PUBLIC_WEB", "APACHE2", "en", "Manual > Documentation", score, "snippet",
                1, 2, null, null, keywordRank, vectorRank);
    }
}
