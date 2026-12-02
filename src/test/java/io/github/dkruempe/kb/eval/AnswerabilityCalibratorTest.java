package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.dkruempe.kb.search.Answerability;
import io.github.dkruempe.kb.search.AnswerabilityFeatures;
import org.junit.jupiter.api.Test;

class AnswerabilityCalibratorTest {

    @Test
    void fitsSeparableSyntheticDataAndReportsOutOfFoldMetrics() {
        List<AnswerabilitySample> samples = synthetic();

        AnswerabilityCalibrator.Training training = AnswerabilityCalibrator.train(samples);

        assertThat(training.rows()).isEqualTo(samples.size());
        assertThat(training.foldMetrics()).hasSize(AnswerabilityCalibrator.FOLDS);
        assertThat(training.auroc()).isGreaterThan(0.9);
        assertThat(training.averagePrecision()).isGreaterThan(0.9);
        assertThat(training.brier()).isLessThan(0.2);
        assertThat(training.riskCoverageAuc()).isLessThan(0.25);
        assertThat(training.model().threshold())
                .isEqualTo(AnswerabilityCalibrator.costThreshold());
        assertThat(AnswerabilityCalibrator.costThreshold()).isCloseTo(10.0 / 11.0, within(1e-12));
        for (AnswerabilityCalibrator.RuleMetrics fold : training.foldMetrics()) {
            assertThat(fold.fpr()).isBetween(0.0, 1.0);
            assertThat(fold.tpr()).isBetween(0.0, 1.0);
        }
        assertThat(training.reliability()).isNotEmpty();

        List<AnswerabilityCalibrator.RuleMetrics> paired =
                AnswerabilityCalibrator.pairedMetrics(training.samples(),
                        training.outOfFoldProbabilities(), training.model().threshold());
        assertThat(paired).extracting(AnswerabilityCalibrator.RuleMetrics::rule)
                .containsExactly("v1", "v2", "mixed", "strict", "calibrated");
    }

    @Test
    void trainingIsDeterministicForTheSameRows() {
        List<AnswerabilitySample> samples = synthetic();

        AnswerabilityCalibrator.Training first = AnswerabilityCalibrator.train(samples);
        AnswerabilityCalibrator.Training second = AnswerabilityCalibrator.train(samples);

        AnswerabilityFeatures probe = samples.get(0).features();
        assertThat(first.model().probability(probe))
                .isCloseTo(second.model().probability(probe), within(1e-12));
        for (int i = 0; i < first.outOfFoldProbabilities().length; i++) {
            assertThat(first.outOfFoldProbabilities()[i])
                    .isCloseTo(second.outOfFoldProbabilities()[i], within(1e-12));
        }
    }

    @Test
    void scoresAndMetricsBehaveOnKnownRankings() {
        double[] scores = {0.9, 0.8, 0.2, 0.1};
        boolean[] labels = {true, true, false, false};

        assertThat(AnswerabilityCalibrator.auroc(scores, labels)).isEqualTo(1.0);
        assertThat(AnswerabilityCalibrator.averagePrecision(scores, labels)).isEqualTo(1.0);
        assertThat(AnswerabilityCalibrator.averagePrecision(
                new double[] {0.9, 0.1, 0.8, 0.2}, labels))
                .isCloseTo(0.75, within(1e-9));
        assertThat(AnswerabilityCalibrator.riskCoverageAuc(scores, labels))
                .isCloseTo((1.0 / 3.0 + 0.5) / 4.0, within(1e-9));
        assertThat(AnswerabilityCalibrator.riskCoverageAuc(
                new double[] {0.1, 0.2, 0.8, 0.9}, labels))
                .isGreaterThan(0.5);
        assertThat(AnswerabilityCalibrator.brier(
                new double[] {1.0, 1.0, 0.0, 0.0}, labels)).isZero();
    }

    private static List<AnswerabilitySample> synthetic() {
        List<AnswerabilitySample> samples = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            double coverage = 0.75 + (i % 20) * 0.01;
            samples.add(sample("pos-" + i, true, coverage, 0.84 + (i % 10) * 0.002));
        }
        for (int i = 0; i < 120; i++) {
            double coverage = 0.10 + (i % 30) * 0.015;
            samples.add(sample("neg-" + i, false, coverage, 0.70 + (i % 20) * 0.002));
        }
        return samples;
    }

    private static AnswerabilitySample sample(String id, boolean positive, double coverage,
            double cosine) {
        boolean answerable = coverage >= 0.55;
        String reason = answerable ? Answerability.REASON_CONFIDENT
                : Answerability.REASON_LOW_COVERAGE;
        Answerability.Verdict v1 = new Answerability.Verdict(answerable, coverage, coverage,
                coverage, false, reason);
        Answerability.Verdict v2 = new Answerability.Verdict(answerable, coverage, coverage,
                coverage, false, reason);
        AnswerabilityFeatures features = new AnswerabilityFeatures(
                coverage, coverage, coverage > 0.5 ? 1.0 : 0.0, cosine,
                positive ? 0.8 : 0.2, 0.0, 0.0, 6.0);
        return new AnswerabilitySample(id, positive, v1, v2, v1, v1, features);
    }

    @Test
    void stratifiedFoldsKeepBothClassesInEveryFold() {
        boolean[] labels = new boolean[40];
        Arrays.fill(labels, 0, 15, true);
        int[] folds = AnswerabilityCalibrator.stratifiedFolds(labels, 5, 42L);

        for (int fold = 0; fold < 5; fold++) {
            int positives = 0;
            int negatives = 0;
            for (int i = 0; i < labels.length; i++) {
                if (folds[i] == fold) {
                    if (labels[i]) {
                        positives++;
                    } else {
                        negatives++;
                    }
                }
            }
            assertThat(positives).isEqualTo(3);
            assertThat(negatives).isEqualTo(5);
        }
    }
}
