package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class RrfFusionTest {

    @Test
    void rewardsCandidatesFoundByBothRankers() {
        Map<Long, Double> fused = RrfFusion.fuse(List.of(1L, 2L), List.of(2L, 3L), 60);

        assertThat(fused.keySet()).containsExactly(2L, 1L, 3L);
        assertThat(fused.get(2L)).isCloseTo(1.0 / 62 + 1.0 / 61,
                org.assertj.core.data.Offset.offset(1e-12));
        assertThat(fused.get(1L)).isCloseTo(1.0 / 61, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(fused.get(3L)).isCloseTo(1.0 / 62, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void keepsBm25OrderOnTies() {
        Map<Long, Double> fused = RrfFusion.fuse(List.of(9L), List.of(4L), 60);

        assertThat(fused.keySet()).containsExactly(9L, 4L);
    }

    @Test
    void handlesEmptyRankings() {
        assertThat(RrfFusion.fuse(List.of(), List.of(), 60)).isEmpty();
    }

    @Test
    void weightKeepsTheLexicalTopHitAheadOfVectorOnlyCandidates() {
        // Default weights: BM25 3.0, unscoped vector 0.4. A BM25-only rank 1
        // (3/61) must beat every vector-only candidate and the damping must
        // still let a shared candidate win.
        Map<Long, Double> fused = RrfFusion.fuse(List.of(10L, 11L), List.of(20L, 10L), 60, 3.0, 0.4);

        assertThat(fused.keySet()).containsExactly(10L, 11L, 20L);
        assertThat(fused.get(10L)).isCloseTo(3.0 / 61 + 0.4 / 62,
                org.assertj.core.data.Offset.offset(1e-12));
        assertThat(fused.get(11L)).isCloseTo(3.0 / 62,
                org.assertj.core.data.Offset.offset(1e-12));
        assertThat(fused.get(20L)).isCloseTo(0.4 / 61,
                org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void bm25OnlyRankOneOutranksADampedVectorTopHit() {
        Map<Long, Double> fused = RrfFusion.fuse(List.of(1L), List.of(2L), 60, 3.0, 0.4);

        assertThat(fused.keySet()).containsExactly(1L, 2L);
    }

    @Test
    void dampedVectorBranchStillLosesToASharedBm25Hit() {
        // The shared candidate collects both branches; a vector-only hit with a
        // better vector rank cannot overtake a BM25 hit of the same rank class.
        Map<Long, Double> fused = RrfFusion.fuse(List.of(1L, 2L), List.of(3L, 1L), 60, 3.0, 0.4);

        assertThat(fused.keySet()).containsExactly(1L, 2L, 3L);
    }

    @Test
    void tableBranchAddsItsOwnRankEvidenceAndKeepsInsertionOrderOnTies() {
        Map<Long, Double> fused = RrfFusion.fuse(List.of(1L), List.of(2L), List.of(3L),
                60, 5.0, 1.0, 5.0);

        assertThat(fused.keySet()).containsExactly(1L, 3L, 2L);
        assertThat(fused.get(3L)).isCloseTo(5.0 / 61, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void zeroWeightRemovesThatBranchFromTheFusion() {
        Map<Long, Double> fused = RrfFusion.fuse(List.of(1L), List.of(2L), 60, 1.0, 0.0);

        assertThat(fused.get(2L)).isZero();
        assertThat(fused.keySet()).containsExactly(1L, 2L);
    }
}
