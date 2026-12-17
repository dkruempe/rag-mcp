package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RetrievalMetricsTest {

    @Test
    void recallCountsQuestionsWithAnyHit() {
        assertThat(RetrievalMetrics.recall(List.of(1, 0, 7))).isEqualTo(2.0 / 3.0);
        assertThat(RetrievalMetrics.recall(List.of(0, 0))).isZero();
        assertThat(RetrievalMetrics.recall(List.of())).isZero();
    }

    @Test
    void mrrUsesReciprocalRankOfFirstHit() {
        assertThat(RetrievalMetrics.mrr(List.of(1, 2, 0))).isEqualTo((1.0 + 0.5) / 3.0);
        assertThat(RetrievalMetrics.mrr(List.of())).isZero();
    }

    @Test
    void recallAtCountsHitsWithinTheCutoff() {
        List<Integer> ranks = List.of(1, 2, 5, 6, 0);
        assertThat(RetrievalMetrics.recallAt(ranks, 1)).isEqualTo(0.2);
        assertThat(RetrievalMetrics.recallAt(ranks, 5)).isEqualTo(0.6);
        assertThat(RetrievalMetrics.recallAt(List.of(0, 0), 5)).isZero();
        assertThat(RetrievalMetrics.recallAt(List.of(), 1)).isZero();
        assertThat(RetrievalMetrics.recallAt(ranks, 0)).isZero();
        assertThat(RetrievalMetrics.recallAt(null, 5)).isZero();
    }

    @Test
    void percentileUsesNearestRank() {
        List<Long> values = List.of(100L, 10L, 20L, 30L, 40L);
        assertThat(RetrievalMetrics.percentile(values, 50)).isEqualTo(30);
        assertThat(RetrievalMetrics.percentile(values, 95)).isEqualTo(100);
        assertThat(RetrievalMetrics.percentile(values, 100)).isEqualTo(100);
        assertThat(RetrievalMetrics.percentile(List.of(), 95)).isZero();
    }

    @Test
    void ndcgMatchesMrrForOneBinaryTarget() {
        List<Integer> ranks = List.of(1, 2, 0);

        assertThat(RetrievalMetrics.ndcg(ranks))
                .isEqualTo((1.0 + 1.0 / (Math.log(3.0) / Math.log(2.0))) / 3.0);
        assertThat(RetrievalMetrics.ndcg(List.of(1))).isEqualTo(1.0);
        assertThat(RetrievalMetrics.ndcg(List.of(0))).isZero();
        assertThat(RetrievalMetrics.ndcg(List.of())).isZero();
    }

    @Test
    void ratioHandlesEmptyDenominator() {
        assertThat(RetrievalMetrics.ratio(1, 4)).isEqualTo(0.25);
        assertThat(RetrievalMetrics.ratio(0, 0)).isZero();
    }

    /**
     * Guards the §7.3 acceptance targets with a representative 30-question
     * ranking (28 hits, 20 at rank 1). The real gold set in
     * {@code src/test/resources/eval/questions.yaml} is loaded by
     * {@link EvalSetLoaderTest}, but running it needs the externally cloned
     * spring-boot-docs corpus and therefore does not belong in a unit test.
     */
    @Test
    void acceptanceTargetsHoldForRepresentativeGoldRanks() {
        List<Integer> ranks = List.of(
                1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
                1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
                2, 2, 2, 2, 2,
                3, 3,
                5,
                0, 0);

        assertThat(RetrievalMetrics.recall(ranks)).isGreaterThanOrEqualTo(0.85);
        assertThat(RetrievalMetrics.mrr(ranks)).isGreaterThanOrEqualTo(0.70);
    }
}
