package io.github.dkruempe.kb.index;

/**
 * Wilson score interval for a binomial proportion at 95 % confidence
 * ({@code z = 1.96}). A sampled self-recall is a proportion over few hundred
 * draws, so the normal approximation would collapse to a zero-width interval
 * at 100 %; Wilson stays valid at the boundaries and for small n.
 */
final class WilsonScore {

    /** Two-sided 95 % normal quantile. */
    private static final double Z = 1.96;

    private WilsonScore() {
    }

    static Interval of(int successes, int trials) {
        if (trials <= 0) {
            return new Interval(0.0, 0.0);
        }
        int bounded = Math.max(0, Math.min(successes, trials));
        double n = trials;
        double p = (double) bounded / n;
        double zSquared = Z * Z;
        double denominator = 1.0 + zSquared / n;
        double centre = (p + zSquared / (2.0 * n)) / denominator;
        double margin = Z * Math.sqrt((p * (1.0 - p) + zSquared / (4.0 * n)) / n)
                / denominator;
        return new Interval(Math.max(0.0, centre - margin),
                Math.min(1.0, centre + margin));
    }

    record Interval(double low, double high) {
    }
}
