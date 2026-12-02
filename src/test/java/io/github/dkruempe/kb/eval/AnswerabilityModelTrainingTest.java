package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.search.AnswerabilityModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Opt-in training run against the live index. Collects positives from the IBM
 * gold set (hit@10 subset) and negatives from the probe file, fits the
 * calibrated gate, writes the serialised model and prints the out-of-fold
 * audit that is recorded in {@code docs/archive/reports/2026-10-29-mcp-audit.md}.
 *
 * <pre>
 * KB_HOME=/path/to/data mvn -Dtest=AnswerabilityModelTrainingTest \
 *     -Dkb.train.answerability=true test
 * </pre>
 */
@EnabledIfSystemProperty(named = "kb.train.answerability", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class AnswerabilityModelTrainingTest {

    private static final String DEFAULT_HOME = System.getProperty("user.dir") + "/data";
    private static final Path GOLD =
            Path.of("src/main/resources/eval/questions-ibm.yaml");
    private static final Path PROBES =
            Path.of("src/main/resources/eval/answerability-negatives.yaml");
    private static final Path MODEL_OUT = Path.of(
            System.getProperty("kb.train.model",
                    "src/main/resources/eval/answerability-model.properties"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String home = System.getProperty("kb.home", DEFAULT_HOME);
        registry.add("kb.home", () -> home);
        registry.add("kb.mode", () -> "serve");
        registry.add("kb.mcp.transport", () -> "none");
        registry.add("kb.embedding.warmup", () -> "false");
        registry.add("kb.eval.file", GOLD::toString);
        registry.add("kb.eval.mode", () -> "hybrid");
        registry.add("kb.eval.top-k", () -> 10);
        registry.add("kb.eval.snippet-tokens", () -> 1000);
        registry.add("kb.eval.output-dir", () -> System.getProperty("java.io.tmpdir")
                + "/kb-answerability-train");
    }

    @Autowired
    private EvalRunner evalRunner;

    @Autowired
    private AnswerabilityProbeLoader probeLoader;

    @Test
    void fitsAndReportsOutOfFoldMetrics() throws Exception {
        evalRunner.run(GOLD);
        evalRunner.runNegatives(PROBES);

        List<AnswerabilitySample> samples = new ArrayList<>();
        samples.addAll(evalRunner.lastPositiveSamples());
        samples.addAll(evalRunner.lastNegativeSamples());
        assertThat(evalRunner.lastPositiveSamples()).hasSizeGreaterThan(100);
        assertThat(evalRunner.lastNegativeSamples()).hasSize(300);

        AnswerabilityCalibrator.Training training = AnswerabilityCalibrator.train(samples);
        AnswerabilityCalibrator.write(training.model(), MODEL_OUT);

        System.out.println("TRAIN rows=" + training.rows()
                + " positives=" + training.positives()
                + " negatives=" + training.negatives()
                + " skipped=" + training.skipped());
        System.out.println("PAIRED");
        for (AnswerabilityCalibrator.RuleMetrics metrics
                : AnswerabilityCalibrator.pairedMetrics(training.samples(),
                        training.outOfFoldProbabilities(), training.model().threshold())) {
            System.out.println(String.format(Locale.ROOT,
                    "%s TP=%d FP=%d FN=%d TN=%d FPR=%.4f TPR=%.4f precision=%.4f rcAuc=%.4f",
                    metrics.rule(), metrics.tp(), metrics.fp(), metrics.fn(), metrics.tn(),
                    metrics.fpr(), metrics.tpr(), metrics.precision(),
                    metrics.riskCoverageAuc()));
        }
        System.out.println("CV");
        for (String rule : List.of("v1", "v2", "calibrated")) {
            AnswerabilityCalibrator.CvSummary summary = training.summaryFor(rule);
            System.out.println(String.format(Locale.ROOT,
                    "SUMMARY %s FPR=%.4f+-%.4f TPR=%.4f+-%.4f rcAuc=%.4f+-%.4f",
                    rule, summary.fprMean(), summary.fprSd(), summary.tprMean(),
                    summary.tprSd(), summary.riskCoverageAucMean(),
                    summary.riskCoverageAucSd()));
        }
        System.out.print(AnswerabilityAudit.cvTable(training));
        System.out.println(String.format(Locale.ROOT,
                "BRIER=%.4f AUROC=%.4f RC_AUC=%.4f threshold=%.4f",
                training.brier(), training.auroc(), training.riskCoverageAuc(),
                training.model().threshold()));
        AnswerabilityCalibrator.OperatingPoint best = training.bestAtFivePercent();
        System.out.println(String.format(Locale.ROOT,
                "BEST_FPR5 threshold=%.4f FPR=%.4f TPR=%.4f precision=%.4f",
                best.threshold(), best.fpr(), best.tpr(), best.precision()));

        // The serialised round-trip must produce identical probabilities.
        AnswerabilityModel reloaded = AnswerabilityModel.parse(
                AnswerabilityCalibrator.toProperties(training.model())).orElseThrow();
        double original = training.model().probability(
                training.samples().get(0).features());
        double parsed = reloaded.probability(training.samples().get(0).features());
        assertThat(parsed).isCloseTo(original, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(training.foldMetrics()).hasSize(AnswerabilityCalibrator.FOLDS);
        assertThat(training.brier()).isBetween(0.0, 1.0);
    }
}
