package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RankingOptimizationPolicyCodecTest {

    private final RankingOptimizationPolicyCodec codec = new RankingOptimizationPolicyCodec();

    @Test
    void defaultsReflectTheDocumentedStandards() {
        RankingOptimizationPolicy policy = RankingOptimizationPolicy.defaults();

        assertThat(policy.quality().maxMrrDrop()).isEqualTo(0.02);
        assertThat(policy.answerability().enabled()).isTrue();
        assertThat(policy.answerability().rule()).isEqualTo("strict");
        assertThat(policy.performance().p95FloorMs()).isEqualTo(150.0);
        assertThat(policy.performance().rerankP95FloorMs()).isEqualTo(400.0);
        assertThat(policy.objective().qualityWeight()).isEqualTo(0.7);
        assertThat(policy.budget().screenCandidates()).isEqualTo(24);
        assertThat(policy.safety().requireManualApply()).isTrue();
        assertThat(codec.write(policy)).contains("\"version\":1");
    }

    @Test
    void roundTripsTheFullDefaultPolicy() {
        RankingOptimizationPolicy policy = codec.parse(codec.write(
                RankingOptimizationPolicy.defaults()));

        assertThat(policy.quality().maxMrrDrop()).isEqualTo(0.02);
        assertThat(policy.quality().minQuestionsPerSplit()).isEqualTo(10);
        assertThat(policy.performance().latencyRepeats()).isEqualTo(3);
    }

    @Test
    void rejectsUnknownKeysAndInvalidValues() {
        assertThatThrownBy(() -> codec.parse("{\"unknown\":true}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown");
        assertThatThrownBy(() -> codec.parse("""
                {"quality":{"maxRecallDrop":0.02,"maxMrrDrop":2.0,"maxStrictMrrDrop":0.02,
                 "minQuestionsPerSplit":10,"exploratoryBelow":20,"allowSmallSets":false}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 0 and 1");
        assertThatThrownBy(() -> codec.parse("""
                {"scope":{"allowedKnobs":["nope"]}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown optimizer knob");
        assertThatThrownBy(() -> codec.parse("""
                {"objective":{"qualityWeight":0,"latencyWeight":0,"qualityMetric":"mrr"}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not both zero");
    }
}
