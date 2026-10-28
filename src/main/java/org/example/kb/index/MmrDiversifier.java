package org.example.kb.index;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
 * document already contributed {@code maxChunksPerDoc} hits is normally never
 * selected, regardless of its relevance. Anchors are the exception: an anchor
 * (the best BM25 chunk of a document) is never blocked by the cap, so the
 * lexically strongest chunk of a document always survives fusion even when
 * higher-fused sibling chunks already filled its budget. Anchors still count
 * toward the cap for the remaining, non-anchor candidates.
 *
 * <p>Each body is tokenized exactly once. The similarity of an unselected
 * candidate to the selected set only grows when the set grows, so
 * {@code bestSimilarity} is kept incrementally and refreshed against the item
 * that was just taken instead of rescanning every selected candidate on every
 * step. This is order-equivalent to the naive greedy scan.
 */
final class MmrDiversifier {

    private static final double EPSILON = 1e-12;

    /**
     * @param anchor the best lexical chunk of its document; exempt from the
     *               per-document cap
     */
    record Candidate(long chunkId, long docId, double relevance, String text, boolean anchor) {

        Candidate(long chunkId, long docId, double relevance, String text) {
            this(chunkId, docId, relevance, text, false);
        }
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
        int size = candidates.size();

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Candidate candidate : candidates) {
            min = Math.min(min, candidate.relevance());
            max = Math.max(max, candidate.relevance());
        }
        double range = max - min;

        List<Prepared> prepared = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            Candidate candidate = candidates.get(index);
            double relevance = range <= EPSILON
                    ? 1.0 - (double) index / Math.max(1, size - 1)
                    : (candidate.relevance() - min) / range;
            prepared.add(new Prepared(candidate.chunkId(), candidate.docId(), relevance,
                    tokens(candidate.text()), candidate.anchor()));
        }

        boolean[] taken = new boolean[size];
        // Maximum Jaccard similarity of each candidate to the selected set; the
        // initial value is the similarity to an empty set.
        double[] bestSimilarity = new double[size];
        // With lambda=1.0 the similarity is multiplied by zero, so keeping the
        // cache up to date would only burn cycles without affecting any score.
        boolean trackSimilarity = weight < 1.0;
        Map<Long, Integer> perDocument = new HashMap<>();
        List<Long> selected = new ArrayList<>(Math.min(limit, size));
        while (selected.size() < limit) {
            Prepared best = null;
            int bestIndex = -1;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int index = 0; index < size; index++) {
                Prepared candidate = prepared.get(index);
                if (taken[index]
                        || (!candidate.anchor()
                                && perDocument.getOrDefault(candidate.docId(), 0) >= perDoc)) {
                    continue;
                }
                double similarity = bestSimilarity[index];
                double score = weight * candidate.relevance() - (1.0 - weight) * similarity;
                if (best == null
                        || score > bestScore + EPSILON
                        || (Math.abs(score - bestScore) <= EPSILON
                                && candidate.relevance() > best.relevance() + EPSILON)) {
                    best = candidate;
                    bestIndex = index;
                    bestScore = score;
                }
            }
            if (best == null) {
                break;
            }
            taken[bestIndex] = true;
            perDocument.merge(best.docId(), 1, Integer::sum);
            selected.add(best.chunkId());
            if (trackSimilarity) {
                updateSimilarities(prepared, taken, bestSimilarity, best.tokens());
            }
        }
        return selected;
    }

    private static void updateSimilarities(List<Prepared> prepared, boolean[] taken,
            double[] bestSimilarity, Set<String> selectedTokens) {
        if (selectedTokens.isEmpty()) {
            return;
        }
        for (int index = 0; index < prepared.size(); index++) {
            if (taken[index] || bestSimilarity[index] >= 1.0) {
                continue;
            }
            Set<String> tokens = prepared.get(index).tokens();
            if (tokens.isEmpty()) {
                continue;
            }
            double similarity = jaccard(tokens, selectedTokens);
            if (similarity > bestSimilarity[index]) {
                bestSimilarity[index] = similarity;
            }
        }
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

    /**
     * Single-pass equivalent of
     * {@code text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")} with
     * empty tokens dropped. Tokens are code point runs whose general category
     * is a letter ({@code \p{L}}) or a number ({@code \p{N}}).
     */
    private static Set<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int length = lower.length();
        Set<String> tokens = new HashSet<>();
        int start = -1;
        for (int index = 0; index < length; ) {
            int codePoint = lower.codePointAt(index);
            if (isLetterOrNumber(codePoint)) {
                if (start < 0) {
                    start = index;
                }
            } else if (start >= 0) {
                tokens.add(lower.substring(start, index));
                start = -1;
            }
            index += Character.charCount(codePoint);
        }
        if (start >= 0) {
            tokens.add(lower.substring(start, length));
        }
        if (tokens.isEmpty()) {
            return Set.of();
        }
        return tokens;
    }

    private static boolean isLetterOrNumber(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.UPPERCASE_LETTER,
                    Character.LOWERCASE_LETTER,
                    Character.TITLECASE_LETTER,
                    Character.MODIFIER_LETTER,
                    Character.OTHER_LETTER,
                    Character.DECIMAL_DIGIT_NUMBER,
                    Character.LETTER_NUMBER,
                    Character.OTHER_NUMBER -> true;
            default -> false;
        };
    }

    private record Prepared(long chunkId, long docId, double relevance, Set<String> tokens,
            boolean anchor) {
    }
}
