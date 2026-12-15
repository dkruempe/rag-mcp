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
        assertThat(policy.quality().minScoreGain()).isEqualTo(0.005);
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
        assertThat(policy.quality().minScoreGain()).isEqualTo(0.005);
        assertThat(policy.quality().minQuestionsPerSplit()).isEqualTo(10);
        assertThat(policy.performance().latencyRepeats()).isEqualTo(3);
    }

    @Test
    void oldPolicyWithoutMinScoreGainDefaultsToFiveThousandths() {
        String json = codec.write(RankingOptimizationPolicy.defaults());
        assertThat(json).contains("\"minScoreGain\":0.005");
        String withoutField = json.replace("\"minScoreGain\":0.005,", "")
                .replace(",\"minScoreGain\":0.005", "");
        assertThat(withoutField).doesNotContain("minScoreGain");

        RankingOptimizationPolicy parsed = codec.parse(withoutField);

        assertThat(parsed.quality().minScoreGain()).isEqualTo(0.005);
    }

    @Test
    void e2eStylePolicyWithoutMinScoreGainParses() {
        RankingOptimizationPolicy parsed = codec.parse("""
                {"version":1,
                 "quality":{"maxRecallDrop":1.0,"maxMrrDrop":1.0,"maxStrictMrrDrop":1.0,
                            "minQuestionsPerSplit":10,"exploratoryBelow":20,
                            "allowSmallSets":true},
                 "answerability":{"enabled":false,"maxFpr":1.0,"minTpr":0.0,"rule":"strict",
                                  "probeFile":"answerability-negatives.yaml"},
                 "performance":{"maxP95RegressionPct":1.0,"p95FloorMs":100000.0,
                                "rerankP95FloorMs":100000.0,"latencyRepeats":1},
                 "objective":{"qualityWeight":0.7,"latencyWeight":0.3,"qualityMetric":"mrr"},
                 "budget":{"screenCandidates":2,"fullCandidates":1,"validateCandidates":1,
                           "maxRuntimeMinutes":5,"splitSeed":42},
                 "scope":{"allowedKnobs":["mmrLambda"]},
                 "safety":{"requireManualApply":true,"requireCorpusFingerprint":true}}
                """);

        assertThat(parsed.quality().minScoreGain()).isEqualTo(0.005);
    }

    @Test
    void mixedAnswerabilityRuleParsesAndRoundTrips() {
        String json = codec.write(RankingOptimizationPolicy.defaults())
                .replace("\"rule\":\"strict\"", "\"rule\":\"mixed\"");

        RankingOptimizationPolicy parsed = codec.parse(json);

        assertThat(parsed.answerability().rule()).isEqualTo("mixed");
        assertThat(codec.write(parsed)).contains("\"rule\":\"mixed\"");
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
