package io.github.dkruempe.kb.eval;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import io.github.dkruempe.kb.search.AnswerabilityModel;

/**
 * Fits and validates the calibrated answerability gate.
 *
 * <p>Model: L2-regularised logistic regression on standardised features,
 * followed by Platt scaling fitted on out-of-fold scores. The decision
 * threshold is the analytic cost optimum
 * {@code costFP / (costFP + costFN)} = 10/11 for the pre-registered 10:1 cost
 * ratio; it is computed once and used unchanged in every fold, so the CV table
 * measures the model, not a per-fold threshold search.
 *
 * <p>All reported numbers come from out-of-fold predictions. The shipped model
 * is then refitted on all rows with a Platt map fitted on the same out-of-fold
 * scores.
 */
public final class AnswerabilityCalibrator {

    public static final long DEFAULT_SEED = 20261030L;
    public static final int FOLDS = 5;
    public static final double FALSE_POSITIVE_COST = 10.0;
    public static final double FALSE_NEGATIVE_COST = 1.0;
    public static final double L2 = 1.0;
    /** Minimum rows required before a fit is attempted at all. */
    public static final int MIN_ROWS = 20;

    private AnswerabilityCalibrator() {
    }

    /** A fitted model plus every number the audit reports, all out-of-fold. */
    public record Training(
            AnswerabilityModel model,
            double[] outOfFoldProbabilities,
            List<AnswerabilitySample> samples,
            int[] foldOf,
            List<RuleMetrics> foldMetrics,
            double fprMean,
            double fprSd,
            double tprMean,
            double tprSd,
            double riskCoverageAucMean,
            double riskCoverageAucSd,
            double brier,
            List<ReliabilityBin> reliability,
            double riskCoverageAuc,
            double auroc,
            double averagePrecision,
            OperatingPoint bestAtFivePercent,
            OperatingPoint costPoint,
            int rows,
            int positives,
            int negatives,
            int skipped) {

        /** Per-fold metrics for one gate on the same fold assignment. */
        public List<RuleMetrics> foldMetricsFor(String rule) {
            List<RuleMetrics> metrics = new ArrayList<>();
            for (int fold = 0; fold < FOLDS; fold++) {
                List<Integer> indices = new ArrayList<>();
                for (int i = 0; i < samples.size(); i++) {
                    if (foldOf[i] == fold) {
                        indices.add(i);
                    }
                }
                boolean[] foldLabels = new boolean[indices.size()];
                boolean[] foldPredicted = new boolean[indices.size()];
                double[] foldScores = new double[indices.size()];
                for (int j = 0; j < indices.size(); j++) {
                    int index = indices.get(j);
                    AnswerabilitySample sample = samples.get(index);
                    foldLabels[j] = sample.positive();
                    switch (rule) {
                        case "v1" -> {
                            foldPredicted[j] = sample.v1Answerable();
                            foldScores[j] = sample.v1() == null ? 0.0 : sample.v1().confidence();
                        }
                        case "v2" -> {
                            foldPredicted[j] = sample.v2Answerable();
                            foldScores[j] = sample.v2() == null
                                    ? (sample.v1() == null ? 0.0 : sample.v1().confidence())
                                    : sample.v2().confidence();
                        }
                        case "mixed" -> {
                            foldPredicted[j] = sample.mixedAnswerable();
                            foldScores[j] = sample.mixedScore();
                        }
                        case "strict" -> {
                            foldPredicted[j] = sample.strictAnswerable();
                            foldScores[j] = sample.strictScore();
                        }
                        default -> {
                            foldPredicted[j] = outOfFoldProbabilities[index] >= model.threshold();
                            foldScores[j] = outOfFoldProbabilities[index];
                        }
                    }
                }
                metrics.add(RuleMetrics.of(rule, foldLabels, foldPredicted, foldScores));
            }
            return metrics;
        }

        /** Mean and standard deviation of FPR/TPR/risk-coverage for one gate. */
        public CvSummary summaryFor(String rule) {
            List<RuleMetrics> metrics = "calibrated".equals(rule)
                    ? foldMetrics : foldMetricsFor(rule);
            double fprMean = mean(metrics, RuleMetrics::fpr);
            double tprMean = mean(metrics, RuleMetrics::tpr);
            double rcMean = mean(metrics, RuleMetrics::riskCoverageAuc);
            return new CvSummary(rule, fprMean, sd(metrics, RuleMetrics::fpr, fprMean),
                    tprMean, sd(metrics, RuleMetrics::tpr, tprMean),
                    rcMean, sd(metrics, RuleMetrics::riskCoverageAuc, rcMean));
        }
    }

    /** Cross-validated mean and standard deviation for one gate. */
    public record CvSummary(String rule, double fprMean, double fprSd, double tprMean,
            double tprSd, double riskCoverageAucMean, double riskCoverageAucSd) {
    }

    /** Confusion matrix and derived rates for one gate on one sample set. */
    public record RuleMetrics(String rule, int tp, int fp, int fn, int tn,
            double fpr, double tpr, double precision, double riskCoverageAuc) {

        public static RuleMetrics of(String rule, boolean[] labels, boolean[] predicted,
                double[] scores) {
            int tp = 0;
            int fp = 0;
            int fn = 0;
            int tn = 0;
            for (int i = 0; i < labels.length; i++) {
                if (labels[i] && predicted[i]) {
                    tp++;
                } else if (labels[i]) {
                    fn++;
                } else if (predicted[i]) {
                    fp++;
                } else {
                    tn++;
                }
            }
            double fpr = fp + tn == 0 ? 0.0 : fp / (double) (fp + tn);
            double tpr = tp + fn == 0 ? 0.0 : tp / (double) (tp + fn);
            double precision = tp + fp == 0 ? 0.0 : tp / (double) (tp + fp);
            return new RuleMetrics(rule, tp, fp, fn, tn, fpr, tpr, precision,
                    AnswerabilityCalibrator.riskCoverageAuc(scores, labels));
        }
    }

    public record ReliabilityBin(double low, double high, int count, double meanPredicted,
            double observedRate) {
    }

    public record OperatingPoint(double threshold, double fpr, double tpr, double precision) {
    }

    record Logistic(double[] means, double[] deviations, double[] weights, double intercept) {

        double logit(double[] values) {
            double z = intercept;
            for (int i = 0; i < weights.length; i++) {
                double sd = deviations[i] == 0.0 ? 1.0 : deviations[i];
                z += weights[i] * ((values[i] - means[i]) / sd);
            }
            return z;
        }
    }

    record Platt(double a, double b) {

        static final Platt IDENTITY = new Platt(1.0, 0.0);

        double probability(double logit) {
            return 1.0 / (1.0 + Math.exp(-(a * logit + b)));
        }
    }

    /**
     * Fits the final model and derives every reported metric from out-of-fold
     * predictions. Rows without features are counted as {@code skipped}.
     */
    public static Training train(List<AnswerabilitySample> all) {
        List<AnswerabilitySample> samples = new ArrayList<>();
        int skipped = 0;
        for (AnswerabilitySample sample : all) {
            if (sample.hasFeatures()) {
                samples.add(sample);
            } else {
                skipped++;
            }
        }
        if (samples.size() < MIN_ROWS) {
            throw new IllegalArgumentException("not enough labelled rows to calibrate: "
                    + samples.size() + " (need " + MIN_ROWS + ")");
        }
        int positives = (int) samples.stream().filter(AnswerabilitySample::positive).count();
        int negatives = samples.size() - positives;
        if (positives < FOLDS || negatives < FOLDS) {
            throw new IllegalArgumentException("need at least " + FOLDS
                    + " rows of each class, have " + positives + "/" + negatives);
        }

        int n = samples.size();
        double[][] x = new double[n][];
        boolean[] labels = new boolean[n];
        for (int i = 0; i < n; i++) {
            x[i] = samples.get(i).features().values();
            labels[i] = samples.get(i).positive();
        }
        int[] foldOf = stratifiedFolds(labels, FOLDS, DEFAULT_SEED);
        double threshold = costThreshold();

        // Outer fold: model trained on the other folds, Platt calibrator fitted
        // on inner out-of-fold scores of that training set.
        double[] oofProbability = new double[n];
        List<RuleMetrics> foldMetrics = new ArrayList<>();
        for (int fold = 0; fold < FOLDS; fold++) {
            List<Integer> trainIdx = new ArrayList<>();
            List<Integer> testIdx = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                (foldOf[i] == fold ? testIdx : trainIdx).add(i);
            }
            Logistic logistic = fitLogistic(subset(x, trainIdx), subsetLabels(labels, trainIdx), L2);
            double[] innerLogits = innerOutOfFoldLogits(
                    subset(x, trainIdx), subsetLabels(labels, trainIdx), DEFAULT_SEED + fold + 1);
            Platt platt = fitPlatt(innerLogits, subsetLabels(labels, trainIdx));
            for (int index : testIdx) {
                oofProbability[index] = platt.probability(logistic.logit(x[index]));
            }
            boolean[] foldPredicted = new boolean[testIdx.size()];
            boolean[] foldLabels = new boolean[testIdx.size()];
            double[] foldScores = new double[testIdx.size()];
            for (int j = 0; j < testIdx.size(); j++) {
                int index = testIdx.get(j);
                foldLabels[j] = labels[index];
                foldScores[j] = oofProbability[index];
                foldPredicted[j] = oofProbability[index] >= threshold;
            }
            foldMetrics.add(RuleMetrics.of("calibrated", foldLabels, foldPredicted, foldScores));
        }

        // Final model on all rows; Platt map fitted on inner out-of-fold logits
        // (equally out-of-sample, and independent of the outer fold models).
        Logistic finalLogistic = fitLogistic(x, labels, L2);
        double[] innerForFinal = innerOutOfFoldLogits(x, labels, DEFAULT_SEED + 100);
        Platt finalPlatt = fitPlatt(innerForFinal, labels);

        boolean[] predicted = new boolean[n];
        for (int i = 0; i < n; i++) {
            predicted[i] = oofProbability[i] >= threshold;
        }
        RuleMetrics full = RuleMetrics.of("calibrated", labels, predicted, oofProbability);
        double fprMean = mean(foldMetrics, m -> m.fpr());
        double fprSd = sd(foldMetrics, m -> m.fpr(), fprMean);
        double tprMean = mean(foldMetrics, m -> m.tpr());
        double tprSd = sd(foldMetrics, m -> m.tpr(), tprMean);
        double rcMean = mean(foldMetrics, m -> m.riskCoverageAuc());
        double rcSd = sd(foldMetrics, m -> m.riskCoverageAuc(), rcMean);

        Properties metadata = new Properties();
        metadata.setProperty("trained_at", Instant.now().toString());
        metadata.setProperty("training_rows", Integer.toString(n));
        metadata.setProperty("training_positives", Integer.toString(positives));
        metadata.setProperty("training_negatives", Integer.toString(negatives));
        metadata.setProperty("skipped_without_statistics", Integer.toString(skipped));
        metadata.setProperty("folds", Integer.toString(FOLDS));
        metadata.setProperty("l2", Double.toString(L2));
        metadata.setProperty("false_positive_cost", Double.toString(FALSE_POSITIVE_COST));
        metadata.setProperty("false_negative_cost", Double.toString(FALSE_NEGATIVE_COST));
        metadata.setProperty("cv_fpr_mean", format(fprMean));
        metadata.setProperty("cv_fpr_sd", format(fprSd));
        metadata.setProperty("cv_tpr_mean", format(tprMean));
        metadata.setProperty("cv_tpr_sd", format(tprSd));
        metadata.setProperty("cv_risk_coverage_auc_mean", format(rcMean));
        metadata.setProperty("cv_risk_coverage_auc_sd", format(rcSd));
        metadata.setProperty("brier", format(brier(oofProbability, labels)));
        metadata.setProperty("pr_auc", format(averagePrecision(oofProbability, labels)));
        AnswerabilityModel model = new AnswerabilityModel(
                finalLogistic.means(),
                finalLogistic.deviations(),
                finalLogistic.weights(),
                finalLogistic.intercept(),
                finalPlatt.a(),
                finalPlatt.b(),
                threshold,
                metadata);

        return new Training(model, oofProbability, List.copyOf(samples), foldOf,
                List.copyOf(foldMetrics), fprMean, fprSd, tprMean, tprSd, rcMean, rcSd,
                brier(oofProbability, labels),
                reliability(oofProbability, labels), full.riskCoverageAuc(),
                auroc(oofProbability, labels), averagePrecision(oofProbability, labels),
                bestAtFivePercent(oofProbability, labels),
                costPoint(oofProbability, labels), n, positives, negatives, skipped);
    }

    /**
     * Paired metrics for every gate on the same rows. The calibrated gate
     * uses the supplied out-of-fold probabilities (or none when the model could
     * not be trained), so v1/v2/mixed/strict/calibrated never see different
     * queries.
     */
    public static List<RuleMetrics> pairedMetrics(List<AnswerabilitySample> samples,
            double[] calibratedProbabilities, double threshold) {
        int n = samples.size();
        boolean[] labels = new boolean[n];
        boolean[] v1 = new boolean[n];
        boolean[] v2 = new boolean[n];
        boolean[] mixed = new boolean[n];
        boolean[] strict = new boolean[n];
        boolean[] calibrated = new boolean[n];
        double[] v1Scores = new double[n];
        double[] v2Scores = new double[n];
        double[] mixedScores = new double[n];
        double[] strictScores = new double[n];
        for (int i = 0; i < n; i++) {
            AnswerabilitySample sample = samples.get(i);
            labels[i] = sample.positive();
            v1[i] = sample.v1Answerable();
            v2[i] = sample.v2Answerable();
            mixed[i] = sample.mixedAnswerable();
            strict[i] = sample.strictAnswerable();
            v1Scores[i] = sample.v1() == null ? 0.0 : sample.v1().confidence();
            v2Scores[i] = sample.v2() == null ? v1Scores[i] : sample.v2().confidence();
            mixedScores[i] = sample.mixedScore();
            strictScores[i] = sample.strictScore();
            if (calibratedProbabilities != null && i < calibratedProbabilities.length) {
                calibrated[i] = calibratedProbabilities[i] >= threshold;
            }
        }
        List<RuleMetrics> metrics = new ArrayList<>();
        metrics.add(RuleMetrics.of("v1", labels, v1, v1Scores));
        metrics.add(RuleMetrics.of("v2", labels, v2, v2Scores));
        metrics.add(RuleMetrics.of("mixed", labels, mixed, mixedScores));
        metrics.add(RuleMetrics.of("strict", labels, strict, strictScores));
        if (calibratedProbabilities != null) {
            metrics.add(RuleMetrics.of("calibrated", labels, calibrated, calibratedProbabilities));
        }
        return metrics;
    }

    /** Analytic cost optimum: predict positive when p >= cFP / (cFP + cFN). */
    public static double costThreshold() {
        return FALSE_POSITIVE_COST / (FALSE_POSITIVE_COST + FALSE_NEGATIVE_COST);
    }

    /**
     * Risk-coverage AUC: rank by score descending, risk at coverage {@code i/n}
     * is the share of negatives among the first {@code i}. Lower is better; the
     * all-negative baseline is the base rate. Suitable as a threshold-free
     * summary of how well a gate orders answerable above unanswerable rows.
     */
    public static double riskCoverageAuc(double[] scores, boolean[] labels) {
        int n = scores.length;
        if (n == 0) {
            return 0.0;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble((Integer i) -> scores[i]).reversed());
        int negatives = 0;
        double area = 0.0;
        for (int i = 0; i < n; i++) {
            if (!labels[order[i]]) {
                negatives++;
            }
            area += negatives / (double) (i + 1);
        }
        return area / n;
    }

    /** Standard AUROC of the score for the positive class; higher is better. */
    public static double auroc(double[] scores, boolean[] labels) {
        int n = scores.length;
        int positives = 0;
        int negatives = 0;
        for (boolean label : labels) {
            if (label) {
                positives++;
            } else {
                negatives++;
            }
        }
        if (positives == 0 || negatives == 0) {
            return 0.5;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble((Integer i) -> scores[i]));
        double rankSum = 0.0;
        int i = 0;
        while (i < n) {
            int j = i;
            while (j + 1 < n && scores[order[j + 1]] == scores[order[i]]) {
                j++;
            }
            double averageRank = (i + 1 + j + 1) / 2.0;
            for (int k = i; k <= j; k++) {
                if (labels[order[k]]) {
                    rankSum += averageRank;
                }
            }
            i = j + 1;
        }
        return (rankSum - positives * (positives + 1) / 2.0) / (positives * (double) negatives);
    }

    /**
     * Average precision (area under the precision-recall curve) of the score
     * for the positive class; higher is better. Ties are scored in score order,
     * matching {@link #auroc(double[], boolean[])}'s treatment of equal scores.
     */
    public static double averagePrecision(double[] scores, boolean[] labels) {
        int n = scores.length;
        int positives = 0;
        for (boolean label : labels) {
            if (label) {
                positives++;
            }
        }
        if (positives == 0) {
            return 0.0;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble((Integer i) -> scores[i]).reversed());
        double area = 0.0;
        int tp = 0;
        for (int i = 0; i < n; i++) {
            if (labels[order[i]]) {
                tp++;
                area += tp / (double) (i + 1);
            }
        }
        return area / positives;
    }

    public static double brier(double[] probabilities, boolean[] labels) {
        if (probabilities.length == 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (int i = 0; i < probabilities.length; i++) {
            double target = labels[i] ? 1.0 : 0.0;
            sum += (probabilities[i] - target) * (probabilities[i] - target);
        }
        return sum / probabilities.length;
    }

    public static List<ReliabilityBin> reliability(double[] probabilities, boolean[] labels) {
        List<ReliabilityBin> bins = new ArrayList<>();
        for (int bin = 0; bin < 10; bin++) {
            double low = bin / 10.0;
            double high = (bin + 1) / 10.0;
            int count = 0;
            double predicted = 0.0;
            int observed = 0;
            for (int i = 0; i < probabilities.length; i++) {
                boolean last = bin == 9;
                boolean inside = probabilities[i] >= low
                        && (last ? probabilities[i] <= high : probabilities[i] < high);
                if (!inside) {
                    continue;
                }
                count++;
                predicted += probabilities[i];
                if (labels[i]) {
                    observed++;
                }
            }
            if (count > 0) {
                bins.add(new ReliabilityBin(low, high, count, predicted / count,
                        observed / (double) count));
            }
        }
        return List.copyOf(bins);
    }

    /** Highest TPR whose FPR stays at or below 5 % on the whole OOF sample. */
    static OperatingPoint bestAtFivePercent(double[] probabilities, boolean[] labels) {
        OperatingPoint best = new OperatingPoint(1.0, 0.0, 0.0, 0.0);
        double[] thresholds = uniqueDescending(probabilities);
        for (double threshold : thresholds) {
            OperatingPoint point = at(probabilities, labels, threshold);
            if (point.fpr() <= 0.05 && point.tpr() > best.tpr()) {
                best = point;
            }
        }
        return best;
    }

    static OperatingPoint costPoint(double[] probabilities, boolean[] labels) {
        return at(probabilities, labels, costThreshold());
    }

    private static OperatingPoint at(double[] probabilities, boolean[] labels, double threshold) {
        boolean[] predicted = new boolean[probabilities.length];
        for (int i = 0; i < probabilities.length; i++) {
            predicted[i] = probabilities[i] >= threshold;
        }
        RuleMetrics metrics = RuleMetrics.of("point", labels, predicted, probabilities);
        return new OperatingPoint(threshold, metrics.fpr(), metrics.tpr(), metrics.precision());
    }

    private static double[] uniqueDescending(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int distinct = 0;
        double previous = Double.NaN;
        for (int i = sorted.length - 1; i >= 0; i--) {
            if (distinct == 0 || sorted[i] != previous) {
                sorted[distinct++] = sorted[i];
                previous = sorted[i];
            }
        }
        double[] result = Arrays.copyOf(sorted, distinct + 1);
        result[distinct] = 1.0;
        return result;
    }

    // --- fitting ---------------------------------------------------------

    static Logistic fitLogistic(double[][] x, boolean[] labels, double lambda) {
        int n = x.length;
        int width = x[0].length;
        double[] means = new double[width];
        double[] deviations = new double[width];
        for (int j = 0; j < width; j++) {
            double sum = 0.0;
            for (double[] row : x) {
                sum += row[j];
            }
            means[j] = sum / n;
            double variance = 0.0;
            for (double[] row : x) {
                double delta = row[j] - means[j];
                variance += delta * delta;
            }
            deviations[j] = Math.sqrt(variance / n);
            if (deviations[j] < 1e-9) {
                deviations[j] = 1.0;
            }
        }
        double[][] z = new double[n][width];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < width; j++) {
                z[i][j] = (x[i][j] - means[j]) / deviations[j];
            }
        }
        int positives = 0;
        for (boolean label : labels) {
            if (label) {
                positives++;
            }
        }
        double base = Math.max(1e-3, Math.min(1.0 - 1e-3, positives / (double) n));
        double intercept = Math.log(base / (1.0 - base));
        double[] weights = new double[width];
        double current = penalizedLogLikelihood(z, labels, weights, intercept, lambda);
        for (int iteration = 0; iteration < 60; iteration++) {
            double[] gradient = new double[width + 1];
            double[][] hessian = new double[width + 1][width + 1];
            for (int i = 0; i < n; i++) {
                double eta = intercept;
                for (int j = 0; j < width; j++) {
                    eta += weights[j] * z[i][j];
                }
                double p = sigmoid(eta);
                double w = Math.max(1e-6, p * (1.0 - p));
                double residual = (labels[i] ? 1.0 : 0.0) - p;
                gradient[0] += residual;
                hessian[0][0] += w;
                for (int j = 0; j < width; j++) {
                    gradient[j + 1] += residual * z[i][j];
                    hessian[0][j + 1] += w * z[i][j];
                    hessian[j + 1][0] += w * z[i][j];
                    for (int k = 0; k < width; k++) {
                        hessian[j + 1][k + 1] += w * z[i][j] * z[i][k];
                    }
                }
            }
            for (int j = 0; j < width; j++) {
                gradient[j + 1] -= lambda * weights[j];
                hessian[j + 1][j + 1] += lambda;
            }
            double[] delta = solve(hessian, gradient);
            if (delta == null) {
                break;
            }
            // Backtracking line search: near-separable folds can make a full
            // Newton step overshoot badly, so accept only a step that improves
            // the penalised log-likelihood. This keeps the fit finite.
            double step = 1.0;
            double[] candidateWeights = null;
            double candidateIntercept = intercept;
            double candidateScore = current;
            while (step > 1e-10) {
                double[] trialWeights = new double[width];
                for (int j = 0; j < width; j++) {
                    trialWeights[j] = weights[j] + step * delta[j + 1];
                }
                double trialIntercept = intercept + step * delta[0];
                double score = penalizedLogLikelihood(z, labels, trialWeights,
                        trialIntercept, lambda);
                if (score >= current - 1e-10) {
                    candidateWeights = trialWeights;
                    candidateIntercept = trialIntercept;
                    candidateScore = score;
                    break;
                }
                step *= 0.5;
            }
            if (candidateWeights == null) {
                break;
            }
            double max = Math.abs(candidateIntercept - intercept);
            for (int j = 0; j < width; j++) {
                max = Math.max(max, Math.abs(candidateWeights[j] - weights[j]));
            }
            intercept = candidateIntercept;
            weights = candidateWeights;
            current = candidateScore;
            if (max < 1e-8) {
                break;
            }
        }
        return new Logistic(means, deviations, weights, intercept);
    }

    private static double penalizedLogLikelihood(double[][] z, boolean[] labels,
            double[] weights, double intercept, double lambda) {
        double sum = 0.0;
        for (int i = 0; i < z.length; i++) {
            double eta = intercept;
            for (int j = 0; j < weights.length; j++) {
                eta += weights[j] * z[i][j];
            }
            double p = sigmoid(eta);
            double target = labels[i] ? 1.0 : 0.0;
            sum += target * Math.log(Math.max(1e-12, p))
                    + (1.0 - target) * Math.log(Math.max(1e-12, 1.0 - p));
        }
        for (double weight : weights) {
            sum -= 0.5 * lambda * weight * weight;
        }
        return sum;
    }

    static Platt fitPlatt(double[] logits, boolean[] labels) {
        int n = logits.length;
        int positives = 0;
        for (boolean label : labels) {
            if (label) {
                positives++;
            }
        }
        int negatives = n - positives;
        if (positives == 0 || negatives == 0) {
            return Platt.IDENTITY;
        }
        double a = 1.0;
        double b = 0.0;
        for (int iteration = 0; iteration < 60; iteration++) {
            double ga = 0.0;
            double gb = 0.0;
            double haa = 0.0;
            double hab = 0.0;
            double hbb = 0.0;
            for (int i = 0; i < n; i++) {
                double target = labels[i]
                        ? (positives + 1.0) / (positives + 2.0)
                        : 1.0 / (negatives + 2.0);
                double p = sigmoid(a * logits[i] + b);
                double w = Math.max(1e-6, p * (1.0 - p));
                double residual = p - target;
                ga += residual * logits[i];
                gb += residual;
                haa += w * logits[i] * logits[i];
                hab += w * logits[i];
                hbb += w;
            }
            haa += 1e-6;
            hbb += 1e-6;
            double det = haa * hbb - hab * hab;
            if (Math.abs(det) < 1e-12) {
                break;
            }
            double da = (gb * hab - ga * hbb) / det;
            double db = (ga * hab - gb * haa) / det;
            a += da;
            b += db;
            if (Math.abs(da) + Math.abs(db) < 1e-10) {
                break;
            }
        }
        if (!(a > 0.0) || Double.isNaN(a) || Double.isNaN(b)) {
            return Platt.IDENTITY;
        }
        return new Platt(a, b);
    }

    /** Logits for each row, predicted by a model that did not train on it. */
    static double[] innerOutOfFoldLogits(double[][] x, boolean[] labels, long seed) {
        int n = x.length;
        double[] logits = new double[n];
        int[] folds = stratifiedFolds(labels, FOLDS, seed);
        for (int fold = 0; fold < FOLDS; fold++) {
            List<Integer> trainIdx = new ArrayList<>();
            List<Integer> testIdx = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                (folds[i] == fold ? testIdx : trainIdx).add(i);
            }
            if (trainIdx.isEmpty() || testIdx.isEmpty()) {
                continue;
            }
            Logistic logistic = fitLogistic(subset(x, trainIdx), subsetLabels(labels, trainIdx), L2);
            for (int index : testIdx) {
                logits[index] = logistic.logit(x[index]);
            }
        }
        return logits;
    }

    static int[] stratifiedFolds(boolean[] labels, int k, long seed) {
        List<Integer> positives = new ArrayList<>();
        List<Integer> negatives = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            (labels[i] ? positives : negatives).add(i);
        }
        java.util.Random random = new java.util.Random(seed);
        java.util.Collections.shuffle(positives, random);
        java.util.Collections.shuffle(negatives, random);
        int[] folds = new int[labels.length];
        for (int i = 0; i < positives.size(); i++) {
            folds[positives.get(i)] = i % k;
        }
        for (int i = 0; i < negatives.size(); i++) {
            folds[negatives.get(i)] = i % k;
        }
        return folds;
    }

    private static double[][] subset(double[][] x, List<Integer> indices) {
        double[][] result = new double[indices.size()][];
        for (int i = 0; i < indices.size(); i++) {
            result[i] = x[indices.get(i)];
        }
        return result;
    }

    private static boolean[] subsetLabels(boolean[] labels, List<Integer> indices) {
        boolean[] result = new boolean[indices.size()];
        for (int i = 0; i < indices.size(); i++) {
            result[i] = labels[indices.get(i)];
        }
        return result;
    }

    /** Gaussian elimination with partial pivoting; null when singular beyond repair. */
    private static double[] solve(double[][] matrix, double[] rhs) {
        int n = rhs.length;
        double[][] a = new double[n][n + 1];
        for (int i = 0; i < n; i++) {
            System.arraycopy(matrix[i], 0, a[i], 0, n);
            a[i][n] = rhs[i];
        }
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(a[pivot][col]) < 1e-12) {
                return null; // NOPMD - a singular matrix is not an empty result
            }
            double[] swap = a[col];
            a[col] = a[pivot];
            a[pivot] = swap;
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / a[col][col];
                for (int k = col; k <= n; k++) {
                    a[row][k] -= factor * a[col][k];
                }
            }
        }
        double[] solution = new double[n];
        for (int row = n - 1; row >= 0; row--) {
            double sum = a[row][n];
            for (int col = row + 1; col < n; col++) {
                sum -= a[row][col] * solution[col];
            }
            solution[row] = sum / a[row][row];
        }
        return solution;
    }

    private static double sigmoid(double value) {
        if (value >= 0) {
            return 1.0 / (1.0 + Math.exp(-value));
        }
        double exp = Math.exp(value);
        return exp / (1.0 + exp);
    }

    private static double mean(List<RuleMetrics> metrics,
            java.util.function.ToDoubleFunction<RuleMetrics> extractor) {
        return metrics.stream().mapToDouble(extractor).average().orElse(0.0);
    }

    private static double sd(List<RuleMetrics> metrics,
            java.util.function.ToDoubleFunction<RuleMetrics> extractor, double mean) {
        if (metrics.size() < 2) {
            return 0.0;
        }
        double sum = 0.0;
        for (RuleMetrics metric : metrics) {
            double delta = extractor.applyAsDouble(metric) - mean;
            sum += delta * delta;
        }
        return Math.sqrt(sum / (metrics.size() - 1));
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    /** Writes the model in stable key order (no timestamp comment, diff-friendly). */
    public static void write(AnswerabilityModel model, java.nio.file.Path target)
            throws java.io.IOException {
        Properties properties = toProperties(model);
        StringBuilder out = new StringBuilder();
        out.append("# Answerability gate: fitted logistic regression + Platt scaling.\n");
        out.append("# Generated by AnswerabilityCalibrator; see docs/SEARCH.md and\n");
        out.append("# docs/archive/reports/2026-10-29-mcp-audit.md. Do not hand-edit: regenerate.\n");
        for (String key : new java.util.TreeSet<>(properties.stringPropertyNames())) {
            out.append(key).append('=').append(properties.getProperty(key)).append('\n');
        }
        java.nio.file.Files.createDirectories(target.getParent());
        java.nio.file.Files.writeString(target, out.toString());
    }

    /** Serialises the model to the properties format read at startup. */
    public static Properties toProperties(AnswerabilityModel model) {
        Properties properties = new Properties();
        properties.setProperty("version", "1");
        properties.setProperty("method", AnswerabilityModel.METHOD);
        properties.setProperty("feature.names",
                String.join(",", io.github.dkruempe.kb.search.AnswerabilityFeatures.NAMES));
        for (int i = 0; i < io.github.dkruempe.kb.search.AnswerabilityFeatures.NAMES.size(); i++) {
            properties.setProperty("feature." + i + ".mean", format(model.mean(i)));
            properties.setProperty("feature." + i + ".sd", format(model.deviation(i)));
            properties.setProperty("feature." + i + ".weight", format(model.weight(i)));
        }
        properties.setProperty("intercept", format(model.intercept()));
        properties.setProperty("platt.a", format(model.plattA()));
        properties.setProperty("platt.b", format(model.plattB()));
        properties.setProperty("threshold", format(model.threshold()));
        for (String key : model.metadata().stringPropertyNames()) {
            properties.setProperty(key, model.metadata().getProperty(key));
        }
        return properties;
    }
}
