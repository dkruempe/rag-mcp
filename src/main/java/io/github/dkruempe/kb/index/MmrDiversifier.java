package io.github.dkruempe.kb.index;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.domain.SearchRequest;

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
 * <p>Each body is tokenized exactly once when similarity can affect a score.
 * The similarity of an unselected candidate to the selected set only grows
 * when the set grows, so {@code bestSimilarity} is kept incrementally and
 * refreshed against the item that was just taken instead of rescanning every
 * selected candidate on every step. This is order-equivalent to the naive
 * greedy scan. At {@code lambda >= 1.0} the similarity term is multiplied by
 * zero, so bodies are not tokenized at all; selection order and the reachable
 * count are unchanged.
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

    record Selection(List<Long> chunkIds, int reachableCount) {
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
        return simulate(candidates, lambda, maxChunksPerDoc, limit, false).chunkIds();
    }

    /**
     * Selects the requested page and reports the exact reachable total in one
     * pass: bodies are tokenized once and the greedy loop stops as soon as both
     * the page and the total are determined.
     *
     * @param lambda          MMR weight in {@code [0,1]}; 1.0 keeps the fused order
     * @param maxChunksPerDoc hard cap per document (values below 1 are treated as 1)
     * @param limit           maximum number of selected chunks for the page
     * @return the requested page prefix plus the exact reachable count
     */
    static Selection selectWithReachable(List<Candidate> candidates, double lambda,
            int maxChunksPerDoc, int limit) {
        if (candidates == null || candidates.isEmpty()) {
            return new Selection(List.of(), 0);
        }
        if (limit <= 0) {
            return new Selection(List.of(), reachableCount(candidates, lambda, maxChunksPerDoc));
        }
        return simulate(candidates, lambda, maxChunksPerDoc, limit, true);
    }

    /**
     * Number of chunks the old full {@code select(..., MAX_RESULTS)} would have
     * returned.
     *
     * <p>The count is exact, not an estimate: greedy MMR is order-dependent
     * only because an anchor may be taken before or after its siblings fill the
     * per-document cap. The simulation stops as soon as both cases are
     * resolved, so anchor-free candidate lists (the common product-scoped case)
     * are counted without tokenization and without a selection loop.
     *
     * <p>This is cheaper than running {@code select(..., MAX_RESULTS)} just to
     * call {@code size()}, but it deliberately reproduces that size, including
     * anchors, the per-document cap and tie handling.
     *
     * @param lambda          MMR weight in {@code [0,1]}; affects the selection order
     * @param maxChunksPerDoc hard cap per document (values below 1 are treated as 1)
     * @return reachable chunks, never more than {@code SearchRequest.MAX_RESULTS}
     */
    static int reachableCount(List<Candidate> candidates, double lambda, int maxChunksPerDoc) {
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        int perDoc = Math.max(1, maxChunksPerDoc);
        // Without anchors the count is order-independent: each document can
        // contribute at most its cap. This is the common product-scoped case
        // and needs no tokenization at all.
        boolean anyAnchor = false;
        Map<Long, Integer> perDocument = new HashMap<>();
        for (Candidate candidate : candidates) {
            anyAnchor |= candidate.anchor();
            perDocument.merge(candidate.docId(), 1, Integer::sum);
        }
        if (!anyAnchor) {
            int total = 0;
            for (int count : perDocument.values()) {
                total += Math.min(count, perDoc);
                if (total >= SearchRequest.MAX_RESULTS) {
                    return SearchRequest.MAX_RESULTS;
                }
            }
            return total;
        }
        return simulate(candidates, lambda, perDoc, 0, true).reachableCount();
    }

    /**
     * @param countReachable when true, keep selecting until the exact reachable
     *                       count is known even after {@code limit} was reached
     */
    private static Selection simulate(List<Candidate> candidates, double lambda,
            int maxChunksPerDoc, int limit, boolean countReachable) {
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

        // With lambda=1.0 the similarity is multiplied by zero, so both body
        // tokenization and similarity tracking would only burn cycles without
        // affecting any score.
        boolean trackSimilarity = weight < 1.0;
        List<Prepared> prepared = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            Candidate candidate = candidates.get(index);
            double relevance = range <= EPSILON
                    ? 1.0 - (double) index / Math.max(1, size - 1)
                    : (candidate.relevance() - min) / range;
            prepared.add(new Prepared(candidate.chunkId(), candidate.docId(), relevance,
                    trackSimilarity ? tokens(candidate.text()) : Set.of(),
                    candidate.anchor()));
        }

        boolean[] taken = new boolean[size];
        // Maximum Jaccard similarity of each candidate to the selected set; the
        // initial value is the similarity to an empty set.
        double[] bestSimilarity = new double[size];
        Map<Long, Integer> perDocument = new HashMap<>();
        // Per-document candidates that are still selectable with or without the
        // cap; only needed when the exact reachable total is requested.
        Map<Long, Integer> remainingAnchors = new HashMap<>();
        Map<Long, Integer> remainingNonAnchors = new HashMap<>();
        List<Long> docIds = new ArrayList<>();
        if (countReachable) {
            for (Prepared candidate : prepared) {
                if (!remainingAnchors.containsKey(candidate.docId())) {
                    docIds.add(candidate.docId());
                    remainingAnchors.put(candidate.docId(), 0);
                    remainingNonAnchors.put(candidate.docId(), 0);
                }
                if (candidate.anchor()) {
                    remainingAnchors.merge(candidate.docId(), 1, Integer::sum);
                } else {
                    remainingNonAnchors.merge(candidate.docId(), 1, Integer::sum);
                }
            }
        }
        List<Long> selected = new ArrayList<>(Math.min(limit, size));
        int reachable = -1;
        while (true) {
            if (selected.size() >= limit
                    && (!countReachable || reachableKnown(perDoc, perDocument,
                            remainingAnchors, remainingNonAnchors))) {
                break;
            }
            if (countReachable && selected.size() >= SearchRequest.MAX_RESULTS) {
                // The old full selection stopped at the same cap.
                reachable = SearchRequest.MAX_RESULTS;
                break;
            }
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
            if (countReachable) {
                if (best.anchor()) {
                    remainingAnchors.merge(best.docId(), -1, Integer::sum);
                } else {
                    remainingNonAnchors.merge(best.docId(), -1, Integer::sum);
                }
            }
            selected.add(best.chunkId());
            if (trackSimilarity) {
                updateSimilarities(prepared, taken, bestSimilarity, best.tokens());
            }
        }
        if (reachable < 0) {
            reachable = countReachable
                    ? exactReachable(perDoc, docIds, perDocument, remainingAnchors,
                            remainingNonAnchors)
                    : selected.size();
        }
        // The combined variant may keep selecting after `limit` to resolve the
        // total; the page is still exactly the prefix the old select() returned.
        List<Long> page = countReachable && selected.size() > limit
                ? new ArrayList<>(selected.subList(0, limit))
                : selected;
        return new Selection(page, reachable);
    }

    /**
     * True when the remaining count of every document can be derived without
     * knowing the order of its remaining candidates: either the cap is already
     * full (no further non-anchor is selectable) or all non-anchors are gone
     * (only exempt anchors are left, and those are always selected).
     */
    private static boolean reachableKnown(int perDoc, Map<Long, Integer> perDocument,
            Map<Long, Integer> remainingAnchors, Map<Long, Integer> remainingNonAnchors) {
        for (Map.Entry<Long, Integer> entry : remainingAnchors.entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            long docId = entry.getKey();
            if (perDocument.getOrDefault(docId, 0) < perDoc
                    && remainingNonAnchors.getOrDefault(docId, 0) > 0) {
                return false;
            }
        }
        return true;
    }

    private static int exactReachable(int perDoc, List<Long> docIds,
            Map<Long, Integer> perDocument, Map<Long, Integer> remainingAnchors,
            Map<Long, Integer> remainingNonAnchors) {
        int total = 0;
        for (long docId : docIds) {
            int selected = perDocument.getOrDefault(docId, 0);
            int anchors = remainingAnchors.getOrDefault(docId, 0);
            int nonAnchors = remainingNonAnchors.getOrDefault(docId, 0);
            // Anchors are never blocked, so every remaining anchor is selected.
            // If the cap is already full or no non-anchor is left, the count is
            // final; otherwise the remaining non-anchors fill the free slots.
            total += selected + anchors
                    + (anchors > 0 ? 0 : Math.min(nonAnchors, Math.max(0, perDoc - selected)));
            if (total >= SearchRequest.MAX_RESULTS) {
                return SearchRequest.MAX_RESULTS;
            }
        }
        return total;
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
