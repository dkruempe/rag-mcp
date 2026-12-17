package io.github.dkruempe.kb.eval;

import java.util.List;

/** Pure metric helpers, kept separate so the definitions stay unit-testable. */
public final class RetrievalMetrics {

    private RetrievalMetrics() {
    }

    /**
     * @param ranks 1-based rank per question, 0 for a miss
     */
    public static double recall(List<Integer> ranks) {
        if (ranks.isEmpty()) {
            return 0.0;
        }
        return (double) ranks.stream().filter(rank -> rank > 0).count() / ranks.size();
    }

    /**
     * Recall at a fixed cut-off: fraction of questions whose first hit is at
     * rank {@code 1..k}. A missing or empty rank list is a zero recall.
     *
     * @param ranks 1-based rank per question, 0 for a miss
     * @param k     positive cut-off (e.g. 1 or 5); non-positive yields zero
     */
    public static double recallAt(List<Integer> ranks, int k) {
        if (ranks == null || ranks.isEmpty() || k <= 0) {
            return 0.0;
        }
        return (double) ranks.stream().filter(rank -> rank > 0 && rank <= k).count()
                / ranks.size();
    }

    /**
     * @param ranks 1-based rank per question, 0 for a miss
     */
    public static double mrr(List<Integer> ranks) {
        if (ranks.isEmpty()) {
            return 0.0;
        }
        return ranks.stream().mapToDouble(rank -> rank > 0 ? 1.0 / rank : 0.0).sum() / ranks.size();
    }

    /**
     * Nearest-rank percentile. {@code percentile} is in (0, 100].
     */
    public static long percentile(List<Long> values, double percentile) {
        if (values.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(sorted.size() - 1, index));
        return sorted.get(index);
    }

    /**
     * Binary-relevance nDCG@K for a single relevant target per question. With
     * one relevant item IDCG is 1, so the value equals 1/log2(rank+1); it is
     * still reported separately because the label model (one gold section) is
     * the thing being asserted, not the arithmetic.
     *
     * @param ranks 1-based rank per question, 0 for a miss
     */
    public static double ndcg(List<Integer> ranks) {
        if (ranks.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (int rank : ranks) {
            if (rank > 0) {
                sum += 1.0 / (Math.log(rank + 1.0) / Math.log(2.0));
            }
        }
        return sum / ranks.size();
    }

    public static double ratio(long numerator, long denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }
}
