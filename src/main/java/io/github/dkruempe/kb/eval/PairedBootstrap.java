package io.github.dkruempe.kb.eval;

import java.util.Random;

/**
 * Paired bootstrap over questions. The unit of resampling is a question, not a
 * hit, because questions are the independent observations; resampling hits
 * would understate the interval. The interval is the percentile interval of
 * the resampled mean difference.
 */
public final class PairedBootstrap {

    private static final int DEFAULT_RESAMPLES = 10_000;
    private static final long DEFAULT_SEED = 42L;

    private PairedBootstrap() {
    }

    /**
     * @param candidate per-question metric of the candidate ranking
     * @param baseline  per-question metric of the baseline ranking
     * @return observed mean difference and its 95 % percentile interval
     */
    public static Interval meanDifference(double[] candidate, double[] baseline) {
        return meanDifference(candidate, baseline, DEFAULT_RESAMPLES, DEFAULT_SEED);
    }

    public static Interval meanDifference(double[] candidate, double[] baseline,
            int resamples, long seed) {
        if (candidate.length != baseline.length) {
            throw new IllegalArgumentException("Paired samples must have the same length");
        }
        int n = candidate.length;
        if (n == 0) {
            return new Interval(0.0, 0.0, 0.0);
        }
        double[] differences = new double[n];
        double observed = 0.0;
        for (int index = 0; index < n; index++) {
            differences[index] = candidate[index] - baseline[index];
            observed += differences[index];
        }
        observed /= n;

        Random random = new Random(seed);
        double[] means = new double[Math.max(1, resamples)];
        for (int resample = 0; resample < means.length; resample++) {
            double sum = 0.0;
            for (int draw = 0; draw < n; draw++) {
                sum += differences[random.nextInt(n)];
            }
            means[resample] = sum / n;
        }
        java.util.Arrays.sort(means);
        return new Interval(observed, percentile(means, 2.5), percentile(means, 97.5));
    }

    /** Nearest-rank percentile of an already sorted array, {@code p} in (0, 100]. */
    private static double percentile(double[] sorted, double percent) {
        int index = (int) Math.ceil(percent / 100.0 * sorted.length) - 1;
        index = Math.max(0, Math.min(sorted.length - 1, index));
        return sorted[index];
    }

    /** Observed mean difference and the closed 95 % interval. */
    public record Interval(double mean, double low, double high) {

        /** True when the interval excludes zero, i.e. the direction is stable. */
        public boolean excludesZero() {
            return (low > 0.0 && high > 0.0) || (low < 0.0 && high < 0.0);
        }
    }
}
