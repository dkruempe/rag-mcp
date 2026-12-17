package io.github.dkruempe.kb.eval;

import java.util.List;
import java.util.Locale;
import java.util.Properties;

import io.github.dkruempe.kb.eval.AnswerabilityCalibrator.OperatingPoint;
import io.github.dkruempe.kb.eval.AnswerabilityCalibrator.ReliabilityBin;
import io.github.dkruempe.kb.eval.AnswerabilityCalibrator.RuleMetrics;
import io.github.dkruempe.kb.eval.AnswerabilityCalibrator.Training;
import io.github.dkruempe.kb.search.Answerability;
import io.github.dkruempe.kb.search.AnswerabilityModel;

/**
 * Renders the paired answerability audit and the calibrated model's five-fold
 * table. Kept separate from {@link EvalRunner} so the same text can be written
 * to the eval output directory and quoted in the audit document.
 */
final class AnswerabilityAudit {

    private AnswerabilityAudit() {
    }

    static String render(AnswerabilityProbeSet probeSet, List<AnswerabilitySample> paired,
            EvalRunner.AnswerabilityCounts counts, Training training, String calibrationNote,
            double threshold, EvalRunner.RequestContract contract, String modelNote) {
        long offCorpus = probeSet.probes().stream()
                .filter(probe -> probe.kind() == AnswerabilityProbe.Kind.OFF_CORPUS).count();
        long nearMiss = probeSet.probes().stream()
                .filter(probe -> probe.kind() == AnswerabilityProbe.Kind.NEAR_MISS).count();
        long ambiguous = probeSet.probes().stream()
                .filter(probe -> probe.kind() == AnswerabilityProbe.Kind.AMBIGUOUS).count();
        long wrongProduct = probeSet.probes().stream()
                .filter(probe -> probe.kind() == AnswerabilityProbe.Kind.WRONG_PRODUCT).count();
        long insufficient = probeSet.probes().stream()
                .filter(probe -> probe.kind() == AnswerabilityProbe.Kind.INSUFFICIENT_EVIDENCE)
                .count();
        long german = probeSet.probes().stream().filter(probe -> "de".equals(probe.lang())).count();
        long positiveRows = paired.stream().filter(AnswerabilitySample::positive).count();
        long negativeRows = paired.size() - positiveRows;

        StringBuilder out = new StringBuilder("# Answerability audit\n\n");
        out.append("Probes: ").append(probeSet.probes().size())
                .append(" (").append(offCorpus).append(" off-corpus, ")
                .append(nearMiss).append(" near-miss, ").append(ambiguous).append(" ambiguous, ")
                .append(wrongProduct).append(" wrong-product, ").append(insufficient)
                .append(" insufficient-evidence, ").append(german).append(" German); ")
                .append("paired positive rows: ").append(positiveRows)
                .append(", paired negative rows: ").append(negativeRows).append(".\n\n");
        out.append("Positive denominators: all valid positives = ")
                .append(counts.positives()).append(" (answerable all = ")
                .append(counts.answerable()).append(", TPR all = ")
                .append(percent(counts.answerableRate())).append("); positives with hit@10 = ")
                .append(counts.withHit()).append(" (answerable with hit = ")
                .append(counts.withHitAnswerable()).append(", TPR@hit10 = ")
                .append(percent(counts.truePositiveRate())).append(").\n\n");
        out.append("Request contract (same mode, topK and snippet budget for positive and ")
                .append("negative rows): mode=")
                .append(contract.mode()).append(", topK=").append(contract.topK())
                .append(", snippetTokens=").append(contract.snippetTokens())
                .append("; ignoreProduct=").append(contract.ignoreProduct())
                .append(", positive product policy=")
                .append(contract.ignoreProduct() ? "null (ignoreProduct)"
                        : "gold question product")
                .append("; negative product policy=probe product when declared, else null")
                .append(".\n\n");
        if (modelNote != null && !modelNote.isBlank()) {
            out.append("Model provenance: ").append(modelNote).append("\n\n");
        }
        out.append("Per-kind, per-language and per-product FPR with Wilson 95 % intervals are ")
                .append("written to `answerability.json` (`byKind`, `byLang`, `byProduct`, ")
                .append("`falsePositiveRateCI`).\n\n");
        out.append("Threshold from the pre-registered 10:1 cost ratio (FP:FN), ")
                .append("p >= cFP/(cFP+cFN): ")
                .append(format(threshold)).append(".\n\n");
        if (calibrationNote != null) {
            out.append("Calibrated gate not trained in this run: ")
                    .append(calibrationNote).append(".\n\n");
        }
        out.append("Negative rows come from the supplied ").append(probeSet.probes().size())
                .append("-probe set; positives are the gold questions whose expected passage ")
                .append("reached the top 10. Every row uses `")
                .append(Answerability.METHOD_V1).append("`, `")
                .append(Answerability.METHOD_V2).append("`, `")
                .append(Answerability.METHOD_MIXED).append("`, `")
                .append(Answerability.METHOD_STRICT).append("` and the calibrated ")
                .append("out-of-fold probability on the same search result.\n\n");

        out.append("## Paired decisions (same run, same queries)\n\n");
        out.append("| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |\n");
        out.append("|---|---|---|---|---|---|---|---|---|\n");
        for (RuleMetrics metrics : AnswerabilityCalibrator.pairedMetrics(paired,
                training == null ? null : training.outOfFoldProbabilities(), threshold)) {
            out.append("| ").append(metrics.rule())
                    .append(" | ").append(metrics.tp())
                    .append(" | ").append(metrics.fp())
                    .append(" | ").append(metrics.fn())
                    .append(" | ").append(metrics.tn())
                    .append(" | ").append(percent(metrics.fpr()))
                    .append(" | ").append(percent(metrics.tpr()))
                    .append(" | ").append(percent(metrics.precision()))
                    .append(" | ").append(format(metrics.riskCoverageAuc()))
                    .append(" |\n");
        }
        out.append('\n');
        if (training == null) {
            out.append("No five-fold table: the calibrated gate needs positives and negatives ")
                    .append("with index statistics in one run.\n");
            return out.toString();
        }

        out.append("## Calibrated five-fold CV (out-of-fold)\n\n");
        out.append("| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |\n");
        out.append("|---|---|---|---|\n");
        for (String rule : List.of("v1", "v2", "mixed", "strict", "calibrated")) {
            AnswerabilityCalibrator.CvSummary summary = training.summaryFor(rule);
            out.append("| ").append(rule)
                    .append(" | ").append(percent(summary.fprMean()))
                    .append(" +- ").append(percent(summary.fprSd()))
                    .append(" | ").append(percent(summary.tprMean()))
                    .append(" +- ").append(percent(summary.tprSd()))
                    .append(" | ").append(format(summary.riskCoverageAucMean()))
                    .append(" +- ").append(format(summary.riskCoverageAucSd()))
                    .append(" |\n");
        }
        out.append('\n');
        out.append("v1, v2, mixed and strict are fixed rules, so their fold spread is ")
                .append("sampling noise, not fitted variance. Only the calibrated row is a ")
                .append("model estimate.\n\n");
        out.append(cvTable(training)).append('\n');
        out.append("Brier score (OOF): ").append(format(training.brier()))
                .append("; AUROC: ").append(format(training.auroc()))
                .append("; PR-AUC: ").append(format(training.averagePrecision()))
                .append("; risk-coverage AUC: ").append(format(training.riskCoverageAuc()))
                .append(".\n\n");

        OperatingPoint best = training.bestAtFivePercent();
        out.append("Best operating point with FPR <= 5 %: threshold ")
                .append(format(best.threshold()))
                .append(", FPR ").append(percent(best.fpr()))
                .append(", TPR ").append(percent(best.tpr()))
                .append(", precision ").append(percent(best.precision())).append(".\n\n");
        OperatingPoint cost = training.costPoint();
        out.append("At the 10:1 cost threshold: FPR ").append(percent(cost.fpr()))
                .append(", TPR ").append(percent(cost.tpr()))
                .append(", precision ").append(percent(cost.precision())).append(".\n\n");
        boolean accepted = best.fpr() <= 0.05 && best.tpr() >= 0.90;
        out.append("Acceptance (FPR <= 5 % at TPR >= 90 %): ")
                .append(accepted ? "met" : "not met").append(".\n\n");

        out.append("## Reliability (out-of-fold)\n\n");
        out.append("| Bin | n | Mean predicted | Observed positive |\n");
        out.append("|---|---|---|---|\n");
        for (ReliabilityBin bin : training.reliability()) {
            out.append("| ").append(format(bin.low())).append("-").append(format(bin.high()))
                    .append(" | ").append(bin.count())
                    .append(" | ").append(format(bin.meanPredicted()))
                    .append(" | ").append(percent(bin.observedRate()))
                    .append(" |\n");
        }
        return out.toString();
    }

    /**
     * Explains whether the calibrated metrics describe the shipped classpath
     * model or an out-of-fold refit on the current run's paired rows.
     */
    static String modelLimitationNote(Training training) {
        if (training == null) {
            return "No calibrated model was trained in this run; the calibrated row is "
                    + "unavailable. The shipped classpath model "
                    + AnswerabilityModel.RESOURCE + " is not evaluated by this audit.";
        }
        Properties refit = training.model().metadata();
        String refitAt = refit.getProperty("trained_at", "unknown");
        String refitRows = refit.getProperty("training_rows", "unknown");
        AnswerabilityModel shipped = AnswerabilityModel.defaultModel().orElse(null);
        if (shipped == null) {
            return "Calibrated metrics come from an out-of-fold refit on this run's paired "
                    + "rows (trained_at=" + refitAt + ", training_rows=" + refitRows
                    + "); no shipped classpath model is available.";
        }
        Properties shippedMeta = shipped.metadata();
        String shippedAt = shippedMeta.getProperty("trained_at", "unknown");
        String shippedRows = shippedMeta.getProperty("training_rows", "unknown");
        if (!refitAt.equals(shippedAt) || !refitRows.equals(shippedRows)) {
            return "Calibrated metrics (calibrated row and five-fold CV) come from an "
                    + "out-of-fold refit on this run's paired rows (trained_at=" + refitAt
                    + ", training_rows=" + refitRows + "), not from the shipped classpath "
                    + "model " + AnswerabilityModel.RESOURCE + " (trained_at=" + shippedAt
                    + ", training_rows=" + shippedRows + "). The shipped model is only "
                    + "exercised when the configured rule is calibrated.";
        }
        return "Calibrated metrics use an out-of-fold refit whose training metadata matches "
                + "the shipped model (" + AnswerabilityModel.RESOURCE + ", trained_at="
                + shippedAt + ", training_rows=" + shippedRows + ").";
    }

    static String cvTable(Training training) {
        StringBuilder out = new StringBuilder();
        out.append("| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |\n");
        out.append("|---|---|---|---|---|---|\n");
        int fold = 0;
        for (RuleMetrics metrics : training.foldMetrics()) {
            int positives = metrics.tp() + metrics.fn();
            int negatives = metrics.fp() + metrics.tn();
            out.append("| ").append(++fold)
                    .append(" | ").append(positives)
                    .append(" | ").append(negatives)
                    .append(" | ").append(percent(metrics.fpr()))
                    .append(" | ").append(percent(metrics.tpr()))
                    .append(" | ").append(format(metrics.riskCoverageAuc()))
                    .append(" |\n");
        }
        out.append("| mean +- sd | ").append(training.positives())
                .append(" | ").append(training.negatives())
                .append(" | ").append(percent(training.fprMean()))
                .append(" +- ").append(percent(training.fprSd()))
                .append(" | ").append(percent(training.tprMean()))
                .append(" +- ").append(percent(training.tprSd()))
                .append(" | ").append(format(training.riskCoverageAucMean()))
                .append(" +- ").append(format(training.riskCoverageAucSd()))
                .append(" |\n");
        return out.toString();
    }

    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.1f %%", value * 100.0);
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
