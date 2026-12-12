package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import org.junit.jupiter.api.Test;

class RankingOptimizerTest {

    @Test
    void candidateGridIsDeterministicBoundedAndSkipsTheActiveValue() {
        KbProperties.ProductProfile baseline = new KbProperties.ProductProfile();
        baseline.setBm25Operator("AND");
        baseline.setMaxChunksPerDoc(2);

        List<RankingProfilePayload> first = RankingOptimizer.screenDeltas(baseline,
                List.of("bm25Operator", "maxChunksPerDoc"), 10);
        List<RankingProfilePayload> second = RankingOptimizer.screenDeltas(baseline,
                List.of("bm25Operator", "maxChunksPerDoc"), 10);

        assertThat(first).hasSizeLessThanOrEqualTo(10);
        assertThat(first.toString()).isEqualTo(second.toString());
        assertThat(first).extracting(RankingProfilePayload::bm25Operator)
                .contains("OR")
                .doesNotContain("AND");
        assertThat(first).extracting(RankingProfilePayload::maxChunksPerDoc)
                .doesNotContain(2);
    }

    @Test
    void limitIsRespected() {
        List<RankingProfilePayload> deltas = RankingOptimizer.screenDeltas(
                new KbProperties.ProductProfile(), RankingOptimizationPolicyTestSupport.knobs(), 3);

        assertThat(deltas).hasSize(3);
    }
}
