package org.example.kb.eval;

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
    void percentileUsesNearestRank() {
        List<Long> values = List.of(100L, 10L, 20L, 30L, 40L);
        assertThat(RetrievalMetrics.percentile(values, 50)).isEqualTo(30);
        assertThat(RetrievalMetrics.percentile(values, 95)).isEqualTo(100);
        assertThat(RetrievalMetrics.percentile(values, 100)).isEqualTo(100);
        assertThat(RetrievalMetrics.percentile(List.of(), 95)).isZero();
    }

    @Test
    void ratioHandlesEmptyDenominator() {
        assertThat(RetrievalMetrics.ratio(1, 4)).isEqualTo(0.25);
        assertThat(RetrievalMetrics.ratio(0, 0)).isZero();
    }
}
