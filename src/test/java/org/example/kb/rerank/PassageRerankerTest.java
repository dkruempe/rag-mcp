package org.example.kb.rerank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchHit;
import org.example.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;

class PassageRerankerTest {

    private final PassageReranker reranker = new PassageReranker(
            mock(ChunkRepository.class), mock(CrossEncoderModel.class), new KbProperties());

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
}
