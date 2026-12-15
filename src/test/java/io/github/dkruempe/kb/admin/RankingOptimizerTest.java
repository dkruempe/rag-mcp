package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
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

    @Test
    void tableScreenScreensPositiveValuesFirst() {
        List<RankingProfilePayload> deltas = RankingOptimizer.screenDeltas(
                new KbProperties.ProductProfile(),
                List.of("tableBranchWeight", "tableBoost"), 2);

        assertThat(deltas).hasSize(2);
        assertThat(deltas.get(0).tableBranchWeight()).isEqualTo(1.0);
        assertThat(deltas.get(1).tableBoost()).isEqualTo(0.5);
    }

    @Test
    void defaultScreenReachesEveryKnobFamilyWithinTheLimit() {
        List<RankingProfilePayload> deltas = RankingOptimizer.screenDeltas(
                new KbProperties.ProductProfile(),
                RankingOptimizationPolicy.defaults().scope().allowedKnobs(), 16);

        assertThat(deltas).hasSize(16);
        assertThat(deltas).anyMatch(delta -> delta.mmrLambda() != null);
        assertThat(deltas).anyMatch(delta -> delta.crossEncoderEnabled() != null);
        assertThat(deltas).anyMatch(delta -> delta.headingVectorBoost() != null);
        assertThat(deltas).anyMatch(delta -> delta.tableBoost() != null);
        assertThat(deltas).anyMatch(delta -> delta.docAuthorityBoost() != null);
        assertThat(deltas).anyMatch(delta -> delta.appendixPenalty() != null);
    }

    @Test
    void effectiveKnobsDropsTableKnobsWithoutTableEvidence() {
        List<String> knobs = List.of("tableBranchEnabled", "bm25Operator",
                "tableBranchWeight", "tableBoost", "mmrLambda", "tableBoostQueryTerms",
                "crossEncoderTopN");

        assertThat(RankingOptimizer.effectiveKnobs(knobs, false))
                .containsExactly("bm25Operator", "mmrLambda", "crossEncoderTopN");
        assertThat(RankingOptimizer.effectiveKnobs(knobs, true))
                .containsExactlyElementsOf(knobs);
    }

    @Test
    void scoreOfRewardsQualityAndPenalizesLatencyAgainstTheCeiling() {
        RankingOptimizationPolicy policy = RankingOptimizationPolicy.defaults();
        EvalReport report = report(0.95, 0.80, 0.80, 50);

        EffectiveProductProfile standard = new EffectiveProductProfile("test", null, null,
                new KbProperties.ProductProfile());
        double standardCeiling = RankingOptimizer.latencyCeiling(standard, 50, policy);
        double standardScore = RankingOptimizer.scoreOf(report, 50, standardCeiling, policy);

        assertThat(standardCeiling).isEqualTo(150.0);
        assertThat(standardScore).isCloseTo(0.7915, within(0.0001));

        KbProperties.ProductProfile rerank = new KbProperties.ProductProfile();
        rerank.setCrossEncoderEnabled(true);
        EffectiveProductProfile rerankProfile = new EffectiveProductProfile("test", null, null,
                rerank);
        double rerankCeiling = RankingOptimizer.latencyCeiling(rerankProfile, 50, policy);

        assertThat(rerankCeiling).isEqualTo(400.0);
        // A slow rerank candidate is penalized below the fast standard profile.
        assertThat(RankingOptimizer.scoreOf(report, 300, rerankCeiling, policy))
                .isLessThan(standardScore);
    }

    @Test
    void tableGateIsInactiveForNeutralProfileAndGlobalDefaults() {
        KbProperties.Search defaults = new KbProperties().getSearch();
        EffectiveProductProfile profile = new EffectiveProductProfile("cics", null, null,
                new KbProperties.ProductProfile());

        assertThat(RankingOptimizer.tableGateActive(profile, defaults)).isFalse();
    }

    @Test
    void tableGateIsActiveWithExplicitPositiveTableBoost() {
        KbProperties.Search defaults = new KbProperties().getSearch();
        KbProperties.ProductProfile product = new KbProperties.ProductProfile();
        product.setTableBoost(1.0);
        EffectiveProductProfile profile = new EffectiveProductProfile("cics", null, null, product);

        assertThat(RankingOptimizer.tableGateActive(profile, defaults)).isTrue();
    }

    @Test
    void tableGateIsActiveWithExplicitPositiveBranchWeight() {
        KbProperties.Search defaults = new KbProperties().getSearch();
        KbProperties.ProductProfile product = new KbProperties.ProductProfile();
        product.setTableBranchWeight(0.5);
        EffectiveProductProfile profile = new EffectiveProductProfile("cics", null, null, product);

        assertThat(RankingOptimizer.tableGateActive(profile, defaults)).isTrue();
    }

    @Test
    void tableGateIsInactiveWhenExplicitlyDisabledEvenWithPositiveBoost() {
        KbProperties.Search defaults = new KbProperties().getSearch();
        KbProperties.ProductProfile product = new KbProperties.ProductProfile();
        product.setTableBranchEnabled(false);
        product.setTableBoost(1.0);
        EffectiveProductProfile profile = new EffectiveProductProfile("cics", null, null, product);

        assertThat(RankingOptimizer.tableGateActive(profile, defaults)).isFalse();
    }

    @Test
    void answerabilityGateReportsEmptyDenominatorsAsAdvisories() {
        RankingOptimizer.GateResult gate = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, "strict"),
                new EvalRunner.NegativeCounts(0, 0, 0, List.of()),
                new EvalRunner.AnswerabilityCounts(4, 2, 4, 2),
                new EvalRunner.AnswerabilityCounts(4, 2, 0, 0));

        assertThat(gate.failures()).isEmpty();
        assertThat(gate.advisories()).contains(
                "answerability FPR not measured (0 probes)",
                "answerability TPR not measured (0 positive rows)");
    }

    @Test
    void answerabilityGateIsEmptyWhenThePolicyIsDisabled() {
        RankingOptimizer.GateResult gate = RankingOptimizer.answerabilityGate(
                answerability(false, 0.10, 0.90, "strict"),
                new EvalRunner.NegativeCounts(0, 0, 0, List.of()),
                new EvalRunner.AnswerabilityCounts(0, 0, 0, 0),
                new EvalRunner.AnswerabilityCounts(0, 0, 0, 0));

        assertThat(gate.failures()).isEmpty();
        assertThat(gate.advisories()).isEmpty();
    }

    @Test
    void answerabilityGateFailsWhenFprExceedsTheLimit() {
        RankingOptimizer.GateResult gate = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, "strict"),
                new EvalRunner.NegativeCounts(10, 7, 7, List.of("p1", "p2", "p3")),
                new EvalRunner.AnswerabilityCounts(10, 10, 10, 10),
                new EvalRunner.AnswerabilityCounts(10, 10, 10, 10));

        assertThat(gate.failures()).singleElement().asString()
                .contains("answerability FPR")
                .contains("0.300")
                .contains("0.100");
    }

    @Test
    void answerabilityGateFailsWhenTprFallsBelowTheLimit() {
        RankingOptimizer.GateResult gate = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, "strict"),
                new EvalRunner.NegativeCounts(10, 10, 10, List.of()),
                new EvalRunner.AnswerabilityCounts(10, 5, 10, 10),
                new EvalRunner.AnswerabilityCounts(10, 5, 10, 5));

        assertThat(gate.failures()).singleElement().asString()
                .contains("answerability TPR")
                .contains("0.500")
                .contains("0.900");
    }

    @Test
    void answerabilityGateSelectsTheCountsOfTheConfiguredRule() {
        EvalRunner.NegativeCounts negatives = new EvalRunner.NegativeCounts(10, 5, 10,
                List.of("p1", "p2", "p3", "p4", "p5"));
        EvalRunner.AnswerabilityCounts positives =
                new EvalRunner.AnswerabilityCounts(10, 10, 10, 10);
        EvalRunner.AnswerabilityCounts strictPositives =
                new EvalRunner.AnswerabilityCounts(10, 10, 10, 10);

        RankingOptimizer.GateResult strict = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, "strict"), negatives, positives,
                strictPositives);
        RankingOptimizer.GateResult v1 = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, "v1"), negatives, positives, strictPositives);
        RankingOptimizer.GateResult trimmed = RankingOptimizer.answerabilityGate(
                answerability(true, 0.10, 0.90, " strict "), negatives, positives,
                strictPositives);

        assertThat(strict.failures()).isEmpty();
        assertThat(trimmed.failures()).isEmpty();
        assertThat(v1.failures()).singleElement().asString()
                .contains("answerability FPR")
                .contains("0.500");
    }

    private static RankingOptimizationPolicy.Answerability answerability(boolean enabled,
            double maxFpr, double minTpr, String rule) {
        return new RankingOptimizationPolicy.Answerability(enabled, maxFpr, minTpr, rule,
                "answerability-negatives.yaml");
    }

    private static EvalReport report(double recall, double mrr, double strictMrr, long p95) {
        return new EvalReport(Instant.now().toString(), "test.yaml", 10, "hybrid", false,
                10, 10, 0, recall, mrr, recall, strictMrr, p95, p95, 0, 0, 0, 0, 0,
                List.of(), List.of(), EvalReport.TableMetrics.EMPTY, null);
    }
}
