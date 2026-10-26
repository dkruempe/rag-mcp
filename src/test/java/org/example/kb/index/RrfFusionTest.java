package org.example.kb.index;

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
}
