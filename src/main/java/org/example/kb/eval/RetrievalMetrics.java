package org.example.kb.eval;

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

    public static double ratio(long numerator, long denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }
}
