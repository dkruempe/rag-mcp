package io.github.dkruempe.kb.index;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion: {@code score(d) = Σ 1 / (k + rank_i(d))}. Rank is
 * 1-based and only the order matters, so BM25 and cosine scores never need to
 * be comparable. Ties keep the first ranking's order (BM25 before vector).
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
        // Insertion order is BM25 first, vector second. The final sort is stable,
        // so a tie between a BM25 hit and a vector-only hit keeps the BM25 hit
        // ahead. Chunk IDs are not a relevance signal.
        Map<Long, Double> scores = new LinkedHashMap<>();
        add(scores, first, rankConstant, Math.max(0.0, firstWeight));
        add(scores, second, rankConstant, Math.max(0.0, secondWeight));
        List<Map.Entry<Long, Double>> ordered = new ArrayList<>(scores.entrySet());
        ordered.sort(Comparator.comparingDouble(entry -> -entry.getValue()));
        Map<Long, Double> sorted = new LinkedHashMap<>();
        for (Map.Entry<Long, Double> entry : ordered) {
            sorted.put(entry.getKey(), entry.getValue());
        }
        return sorted;
    }

    static Map<Long, Double> fuse(List<Long> first, List<Long> second, List<Long> third, int k,
            double firstWeight, double secondWeight, double thirdWeight) {
        int rankConstant = Math.max(1, k);
        Map<Long, Double> scores = new LinkedHashMap<>();
        add(scores, first, rankConstant, Math.max(0.0, firstWeight));
        add(scores, second, rankConstant, Math.max(0.0, secondWeight));
        add(scores, third, rankConstant, Math.max(0.0, thirdWeight));
        List<Map.Entry<Long, Double>> ordered = new ArrayList<>(scores.entrySet());
        ordered.sort(Comparator.comparingDouble(entry -> -entry.getValue()));
        Map<Long, Double> sorted = new LinkedHashMap<>();
        for (Map.Entry<Long, Double> entry : ordered) {
            sorted.put(entry.getKey(), entry.getValue());
        }
        return sorted;
    }

    private static void add(Map<Long, Double> scores, List<Long> ranking, int k, double weight) {
        for (int index = 0; index < ranking.size(); index++) {
            long chunkId = ranking.get(index);
            scores.merge(chunkId, weight / (k + index + 1), Double::sum);
        }
    }
}
