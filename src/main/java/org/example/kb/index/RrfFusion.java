package org.example.kb.index;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion: {@code score(d) = Σ 1 / (k + rank_i(d))}. Rank is
 * 1-based and only the order matters, so BM25 and cosine scores never need to
 * be comparable. Ties are broken by chunk id for deterministic output.
 */
final class RrfFusion {

    private RrfFusion() {
    }

    static Map<Long, Double> fuse(List<Long> first, List<Long> second, int k) {
        return fuse(first, second, k, 1.0, 1.0);
    }

    static Map<Long, Double> fuse(List<Long> first, List<Long> second, int k,
            double firstWeight, double secondWeight) {
        int rankConstant = Math.max(1, k);
        Map<Long, Double> scores = new HashMap<>();
        add(scores, first, rankConstant, Math.max(0.0, firstWeight));
        add(scores, second, rankConstant, Math.max(0.0, secondWeight));
        Map<Long, Double> sorted = new LinkedHashMap<>();
        scores.entrySet().stream()
                .sorted(Comparator.<Map.Entry<Long, Double>>comparingDouble(entry -> -entry.getValue())
                        .thenComparingLong(Map.Entry::getKey))
                .forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
        return sorted;
    }

    private static void add(Map<Long, Double> scores, List<Long> ranking, int k, double weight) {
        for (int index = 0; index < ranking.size(); index++) {
            long chunkId = ranking.get(index);
            scores.merge(chunkId, weight / (k + index + 1), Double::sum);
        }
    }
}
