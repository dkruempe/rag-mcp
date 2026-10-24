package org.example.kb.index;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Greedy Maximal Marginal Relevance (MMR) over the fused candidate list.
 *
 * <p>Relevance is the min-max normalized fusion score, so RRF and BM25 scores
 * do not need to be comparable. Similarity is the Jaccard overlap of lowercase
 * body tokens; no query or document embedding is required. When all fusion
 * scores are equal, relevance falls back to the candidate's input rank so that
 * {@code lambda=1} still reproduces the pre-MMR order.
 *
 * <p>The per-document chunk cap is a hard constraint: a candidate whose
 * document already contributed {@code maxChunksPerDoc} hits is never selected,
 * regardless of its relevance.
 */
final class MmrDiversifier {

    private static final double EPSILON = 1e-12;

    record Candidate(long chunkId, long docId, double relevance, String text) {
    }

    private MmrDiversifier() {
    }

    /**
     * @param lambda          MMR weight in {@code [0,1]}; 1.0 keeps the fused order
     * @param maxChunksPerDoc hard cap per document (values below 1 are treated as 1)
     * @param limit           maximum number of selected chunks
     * @return selected chunk ids in MMR order
     */
    static List<Long> select(List<Candidate> candidates, double lambda,
            int maxChunksPerDoc, int limit) {
        if (candidates == null || candidates.isEmpty() || limit <= 0) {
            return List.of();
        }
        double weight = Math.max(0.0, Math.min(1.0, lambda));
        int perDoc = Math.max(1, maxChunksPerDoc);

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Candidate candidate : candidates) {
            min = Math.min(min, candidate.relevance());
            max = Math.max(max, candidate.relevance());
        }
        double range = max - min;

        List<Prepared> prepared = new ArrayList<>(candidates.size());
        for (int index = 0; index < candidates.size(); index++) {
            Candidate candidate = candidates.get(index);
            double relevance = range <= EPSILON
                    ? 1.0 - (double) index / Math.max(1, candidates.size() - 1)
                    : (candidate.relevance() - min) / range;
            prepared.add(new Prepared(candidate.chunkId(), candidate.docId(), relevance,
                    tokens(candidate.text()), index));
        }

        boolean[] taken = new boolean[prepared.size()];
        Map<Long, Integer> perDocument = new HashMap<>();
        List<Long> selected = new ArrayList<>();
        while (selected.size() < limit) {
            Prepared best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Prepared candidate : prepared) {
                if (taken[candidate.index()]
                        || perDocument.getOrDefault(candidate.docId(), 0) >= perDoc) {
                    continue;
                }
                double similarity = maxSimilarity(candidate.tokens(), prepared, taken);
                double score = weight * candidate.relevance() - (1.0 - weight) * similarity;
                if (best == null
                        || score > bestScore + EPSILON
                        || (Math.abs(score - bestScore) <= EPSILON
                                && candidate.relevance() > best.relevance() + EPSILON)) {
                    best = candidate;
                    bestScore = score;
                }
            }
            if (best == null) {
                break;
            }
            taken[best.index()] = true;
            perDocument.merge(best.docId(), 1, Integer::sum);
            selected.add(best.chunkId());
        }
        return selected;
    }

    private static double maxSimilarity(Set<String> tokens, List<Prepared> prepared,
            boolean[] taken) {
        double maximum = 0.0;
        for (Prepared selected : prepared) {
            if (taken[selected.index()]) {
                maximum = Math.max(maximum, jaccard(tokens, selected.tokens()));
                if (maximum >= 1.0) {
                    return maximum;
                }
            }
        }
        return maximum;
    }

    private static double jaccard(Set<String> first, Set<String> second) {
        if (first.isEmpty() || second.isEmpty()) {
            return 0.0;
        }
        Set<String> smaller = first.size() <= second.size() ? first : second;
        Set<String> larger = smaller == first ? second : first;
        int intersection = 0;
        for (String token : smaller) {
            if (larger.contains(token)) {
                intersection++;
            }
        }
        int union = first.size() + second.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private static Set<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(token -> !token.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private record Prepared(long chunkId, long docId, double relevance, Set<String> tokens,
            int index) {
    }
}
