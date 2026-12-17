package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;

class MmrDiversifierTest {

    private static MmrDiversifier.Candidate candidate(long chunkId, long docId, double relevance,
            String text) {
        return new MmrDiversifier.Candidate(chunkId, docId, relevance, text);
    }

    private static MmrDiversifier.Candidate anchored(long chunkId, long docId, double relevance,
            String text) {
        return new MmrDiversifier.Candidate(chunkId, docId, relevance, text, true);
    }

    @Test
    void downRanksNearDuplicatesBelowDiverseCandidates() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 2L, 0.95, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 3L, 0.9, "configure the mail sender host and port"),
                candidate(4L, 4L, 0.1, "unrelated release notes"));

        List<Long> selected = MmrDiversifier.select(candidates, 0.7, 2, 4);

        assertThat(selected).containsExactly(1L, 3L, 2L, 4L);
    }

    @Test
    void lambdaOneKeepsTheFusedOrder() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 2L, 0.95, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 3L, 0.9, "configure the mail sender host and port"),
                candidate(4L, 4L, 0.1, "unrelated release notes"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 4))
                .containsExactly(1L, 2L, 3L, 4L);
    }

    @Test
    void equalScoresFallBackToInputOrderAtLambdaOne() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(9L, 1L, 0.5, "alpha beta"),
                candidate(4L, 2L, 0.5, "gamma delta"),
                candidate(7L, 3L, 0.5, "epsilon zeta"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 3))
                .containsExactly(9L, 4L, 7L);
    }

    @Test
    void keepsThePerDocumentCapAsHardLimit() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 1L, 0.99, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 2L, 0.8, "configure the mail sender host and port"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 1, 3)).containsExactly(1L, 3L);
    }

    @Test
    void anchorIsNotBlockedByThePerDocumentCap() {
        // Two higher-fused siblings of the same document would fill a cap of 2
        // and hide the lexically strongest chunk without the anchor.
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(11L, 1L, 1.0, "lock table lock table acquires a lock"),
                candidate(12L, 1L, 0.99, "lock table acquires a lock"),
                anchored(10L, 1L, 0.5, "lock table"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 3))
                .containsExactly(11L, 12L, 10L);
        // Without the anchor the same input is capped.
        assertThat(MmrDiversifier.select(List.of(
                candidate(11L, 1L, 1.0, "lock table lock table acquires a lock"),
                candidate(12L, 1L, 0.99, "lock table acquires a lock"),
                candidate(10L, 1L, 0.5, "lock table")), 1.0, 2, 3))
                .containsExactly(11L, 12L);
    }

    @Test
    void anchorStillCountsTowardTheCapForNonAnchors() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                anchored(1L, 1L, 1.0, "alpha beta"),
                candidate(2L, 1L, 0.9, "alpha beta"),
                candidate(3L, 1L, 0.8, "alpha beta"),
                candidate(4L, 2L, 0.1, "gamma delta"));

        // Anchor 1 uses the first slot of document 1, 2 the second; 3 stays
        // blocked even though its own slot would be free under a cap of 2.
        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 4))
                .containsExactly(1L, 2L, 4L);
    }

    @Test
    void respectsTopKAndHandlesEmptyInput() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "alpha beta"),
                candidate(2L, 2L, 0.9, "gamma delta"));

        assertThat(MmrDiversifier.select(candidates, 0.7, 2, 1)).containsExactly(1L);
        assertThat(MmrDiversifier.select(List.of(), 0.7, 2, 5)).isEmpty();
        assertThat(MmrDiversifier.select(candidates, 0.7, 2, 0)).isEmpty();
    }

    // ------------------------------------------------------------------
    // Truncated selection and exact reachable total
    // ------------------------------------------------------------------

    @Test
    void reachableCountMatchesTheFullSelectionOnRandomizedCandidates() {
        Random random = new Random(20261103L);
        for (int trial = 0; trial < 3200; trial++) {
            int count = random.nextInt(81);
            List<MmrDiversifier.Candidate> candidates = randomCandidates(random, count);
            double lambda = LAMBDAS[random.nextInt(LAMBDAS.length)];
            int cap = CAPS[random.nextInt(CAPS.length)];

            int full = MmrDiversifier.select(candidates, lambda, cap,
                    SearchRequest.MAX_RESULTS).size();

            assertThat(MmrDiversifier.reachableCount(candidates, lambda, cap))
                    .as("trial %d candidates=%d lambda=%s cap=%d", trial, count, lambda, cap)
                    .isEqualTo(full);
        }
    }

    @Test
    void anyLimitedSelectionIsAPrefixOfTheFullSelection() {
        Random random = new Random(20261104L);
        for (int trial = 0; trial < 1600; trial++) {
            int count = random.nextInt(81);
            List<MmrDiversifier.Candidate> candidates = randomCandidates(random, count);
            double lambda = LAMBDAS[random.nextInt(LAMBDAS.length)];
            int cap = CAPS[random.nextInt(CAPS.length)];
            List<Long> full = MmrDiversifier.select(candidates, lambda, cap,
                    SearchRequest.MAX_RESULTS);
            int limit = random.nextInt(full.size() + 3);
            List<Long> expected = full.subList(0, Math.min(limit, full.size()));

            assertThat(MmrDiversifier.select(candidates, lambda, cap, limit))
                    .as("trial %d limit=%d full=%d", trial, limit, full.size())
                    .containsExactlyElementsOf(expected);
            // A limit beyond the reachable count never invents extra chunks.
            assertThat(MmrDiversifier.select(candidates, lambda, cap, full.size() + 25))
                    .as("trial %d", trial)
                    .containsExactlyElementsOf(full);
        }
    }

    @Test
    void reachableCountIsExactWhenAnAnchorArrivesAfterTheCapFilled() {
        // Anchor last: two non-anchor siblings fill the cap of 2, then the
        // exempt anchor still gets selected, so three chunks are reachable.
        List<MmrDiversifier.Candidate> lateAnchor = List.of(
                candidate(11L, 1L, 1.0, "lock table lock table acquires a lock"),
                candidate(12L, 1L, 0.99, "lock table acquires a lock"),
                anchored(10L, 1L, 0.5, "lock table"));
        assertThat(MmrDiversifier.select(lateAnchor, 1.0, 2, SearchRequest.MAX_RESULTS))
                .containsExactly(11L, 12L, 10L);
        assertThat(MmrDiversifier.reachableCount(lateAnchor, 1.0, 2)).isEqualTo(3);

        // Anchor first: it uses one of the two cap slots, so only two chunks
        // are reachable. The count is order-dependent by design, exactly like
        // the greedy selection it mirrors.
        List<MmrDiversifier.Candidate> earlyAnchor = List.of(
                anchored(10L, 1L, 1.0, "lock table"),
                candidate(11L, 1L, 0.9, "lock table lock table acquires a lock"),
                candidate(12L, 1L, 0.8, "lock table acquires a lock"));
        assertThat(MmrDiversifier.select(earlyAnchor, 1.0, 2, SearchRequest.MAX_RESULTS))
                .containsExactly(10L, 11L);
        assertThat(MmrDiversifier.reachableCount(earlyAnchor, 1.0, 2)).isEqualTo(2);
    }

    @Test
    void combinedSelectionKeepsThePagePrefixAndTheExactTotal() {
        Random random = new Random(20261105L);
        for (int trial = 0; trial < 1600; trial++) {
            int count = random.nextInt(81);
            List<MmrDiversifier.Candidate> candidates = randomCandidates(random, count);
            double lambda = LAMBDAS[random.nextInt(LAMBDAS.length)];
            int cap = CAPS[random.nextInt(CAPS.length)];
            int limit = random.nextInt(21);
            List<Long> full = MmrDiversifier.select(candidates, lambda, cap,
                    SearchRequest.MAX_RESULTS);

            MmrDiversifier.Selection selection =
                    MmrDiversifier.selectWithReachable(candidates, lambda, cap, limit);

            assertThat(selection.reachableCount())
                    .as("trial %d total", trial)
                    .isEqualTo(full.size());
            assertThat(selection.chunkIds())
                    .as("trial %d limit=%d", trial, limit)
                    .containsExactlyElementsOf(full.subList(0, Math.min(limit, full.size())));
        }
    }

    @Test
    void reachableCountIsCappedAtMaxResults() {
        List<MmrDiversifier.Candidate> candidates = new ArrayList<>();
        for (long index = 0; index < 260; index++) {
            candidates.add(candidate(index + 1, index + 1, 1.0 - index / 1000.0,
                    "alpha beta"));
        }

        int full = MmrDiversifier.select(candidates, 1.0, 2, SearchRequest.MAX_RESULTS).size();
        assertThat(full).isEqualTo(SearchRequest.MAX_RESULTS);
        assertThat(MmrDiversifier.reachableCount(candidates, 1.0, 2))
                .isEqualTo(SearchRequest.MAX_RESULTS);
        // The old code always passed MAX_RESULTS as the limit; a page limit
        // above one document per result still selects exactly that cap.
        assertThat(MmrDiversifier.select(candidates, 1.0, 2, SearchRequest.MAX_RESULTS))
                .hasSize(SearchRequest.MAX_RESULTS);
    }

    @Test
    void lambdaOneKeepsSmallAndLargeSelectionsEquivalentToTheTokenizingOracle() {
        // Tokenization is an internal detail with no observable counter seam;
        // the oracle always tokenizes, so an exact-match result on large, text-
        // heavy candidate lists covers the skip-tokenization path at lambda=1.
        Random random = new Random(20261217L);
        for (int trial = 0; trial < 400; trial++) {
            int count = trial < 200 ? 1 + random.nextInt(12) : 40 + random.nextInt(160);
            List<MmrDiversifier.Candidate> candidates = randomCandidates(random, count);
            for (int cap : CAPS) {
                List<Long> expected = referenceSelect(candidates, 1.0, cap, 20);
                assertThat(MmrDiversifier.select(candidates, 1.0, cap, 20))
                        .as("trial %d count=%d cap=%d", trial, count, cap)
                        .containsExactlyElementsOf(expected);
                assertThat(MmrDiversifier.selectWithReachable(candidates, 1.0, cap, 20)
                        .chunkIds())
                        .as("trial %d count=%d cap=%d", trial, count, cap)
                        .containsExactlyElementsOf(
                                expected.subList(0, Math.min(20, expected.size())));
                assertThat(MmrDiversifier.reachableCount(candidates, 1.0, cap))
                        .as("trial %d count=%d cap=%d", trial, count, cap)
                        .isEqualTo(MmrDiversifier.select(candidates, 1.0, cap,
                                SearchRequest.MAX_RESULTS).size());
            }
        }
    }

    @Test
    void lambdaOnePreservesPerDocumentCapAndAnchorSelection() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "lock table acquires a lock"),
                candidate(2L, 1L, 0.99, "lock table acquires a lock again"),
                candidate(3L, 1L, 0.98, "third sibling"),
                anchored(4L, 1L, 0.5, "the lexical anchor"),
                candidate(5L, 2L, 0.9, "configure host and port"),
                anchored(6L, 2L, 0.4, "another anchor"));
        for (int cap : new int[] {1, 2, 3}) {
            assertThat(MmrDiversifier.select(candidates, 1.0, cap, 6))
                    .containsExactlyElementsOf(referenceSelect(candidates, 1.0, cap, 6));
            assertThat(MmrDiversifier.reachableCount(candidates, 1.0, cap))
                    .isEqualTo(referenceSelect(candidates, 1.0, cap,
                            SearchRequest.MAX_RESULTS).size());
        }
    }

    // ------------------------------------------------------------------
    // Equivalence with the previous greedy implementation
    // ------------------------------------------------------------------

    private static final double[] LAMBDAS = {0.0, 0.3, 0.7, 0.9, 1.0};
    private static final int[] CAPS = {1, 2, 4};
    private static final int[] LIMITS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
            17, 18, 19, 20};
    private static final String[] SEPARATORS = {" ", ", ", " -- ", "_", "/", "\n", "  ", "\u00a0",
            ".", "-", ""};
    private static final String[] VOCABULARY = {
            "lock", "table", "db2", "z/os", "cics", "cobol", "job", "step", "batch",
            "\u00c4\u00d6\u00dc", "stra\u00dfe", "na\u00efve", "\u0130stanbul", "\u6570\u636e",
            "\u30d0\u30c3\u30c1", "\u0663", "\u2167", "\u00bd", "\u2460",
            "\ud801\udc00\ud801\udc28", "\ud835\udfd8", "UTF8", "x86", "42", "snake_case",
            "don't", "e-mail", "\u03b1\u03b2\u03b3"
    };

    @Test
    void matchesReferenceGreedyOrderOnRandomizedCandidates() {
        Random random = new Random(20261028L);
        for (int trial = 0; trial < 3200; trial++) {
            int count = random.nextInt(81);
            List<MmrDiversifier.Candidate> candidates = randomCandidates(random, count);
            double lambda = LAMBDAS[random.nextInt(LAMBDAS.length)];
            int cap = CAPS[random.nextInt(CAPS.length)];
            int limit = random.nextInt(21);
            assertSameSelection(candidates, lambda, cap, limit, "trial " + trial);
        }
    }

    @Test
    void matchesReferenceForEveryLambdaCapLimitCombination() {
        Random random = new Random(7L);
        List<List<MmrDiversifier.Candidate>> cases = List.of(
                randomCandidates(random, 18),
                // Duplicate chunk ids, duplicate documents, duplicate and tied scores.
                List.of(
                        candidate(1L, 1L, 0.5, "alpha beta"),
                        candidate(1L, 1L, 0.5, "alpha beta"),
                        candidate(2L, 1L, 0.5, "alpha beta gamma"),
                        candidate(3L, 2L, 0.5, "gamma delta"),
                        candidate(4L, 2L, 0.5, "gamma delta"),
                        candidate(5L, 3L, 0.5, ""),
                        candidate(6L, 3L, 0.5, null),
                        candidate(7L, 3L, 0.5, "   "),
                        candidate(8L, 4L, 0.5, "LOCK TABLE"),
                        candidate(9L, 4L, 0.5, "lock table")));
        int checked = 0;
        for (List<MmrDiversifier.Candidate> candidates : cases) {
            for (double lambda : LAMBDAS) {
                for (int cap : CAPS) {
                    for (int limit : LIMITS) {
                        assertSameSelection(candidates, lambda, cap, limit,
                                "grid lambda=" + lambda + " cap=" + cap + " limit=" + limit);
                        checked++;
                    }
                }
            }
        }
        assertThat(checked).isEqualTo(2 * LAMBDAS.length * CAPS.length * LIMITS.length);
    }

    @Test
    void matchesReferenceForNonFiniteRelevanceAndEmptyBodies() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, Double.NaN, "alpha beta"),
                candidate(2L, 2L, Double.POSITIVE_INFINITY, "beta gamma"),
                candidate(3L, 3L, Double.NEGATIVE_INFINITY, "gamma delta"),
                candidate(4L, 4L, 0.0, ""),
                candidate(5L, 5L, 1.0, null),
                candidate(6L, 1L, 1.0, "alpha beta"));
        for (double lambda : LAMBDAS) {
            for (int cap : CAPS) {
                for (int limit : LIMITS) {
                    assertSameSelection(candidates, lambda, cap, limit,
                            "non-finite lambda=" + lambda);
                }
            }
        }
    }

    private static void assertSameSelection(List<MmrDiversifier.Candidate> candidates,
            double lambda, int cap, int limit, String context) {
        List<Long> expected = referenceSelect(candidates, lambda, cap, limit);
        List<Long> actual = MmrDiversifier.select(candidates, lambda, cap, limit);
        assertThat(actual)
                .as(context + " candidates=" + candidates.size())
                .containsExactlyElementsOf(expected);
    }

    private static List<MmrDiversifier.Candidate> randomCandidates(Random random, int count) {
        List<MmrDiversifier.Candidate> candidates = new ArrayList<>(count);
        long chunkId = 0;
        double previousRelevance = 0.5;
        for (int index = 0; index < count; index++) {
            chunkId = random.nextInt(12) == 0 && index > 0
                    ? candidates.get(index - 1).chunkId()
                    : chunkId + 1 + random.nextInt(3);
            long docId = 1 + random.nextInt(9);
            previousRelevance = randomRelevance(random, previousRelevance);
            // Anchors are rare in the real pipeline (one per document).
            boolean anchor = random.nextInt(5) == 0;
            candidates.add(new MmrDiversifier.Candidate(chunkId, docId, previousRelevance,
                    randomText(random), anchor));
        }
        return candidates;
    }

    private static double randomRelevance(Random random, double previous) {
        return switch (random.nextInt(10)) {
            case 0 -> 0.0;
            case 1 -> 1.0;
            case 2 -> 0.5;
            case 3 -> previous;
            case 4 -> -0.25;
            case 5 -> 0.7;
            default -> Math.round(random.nextDouble() * 100.0) / 100.0;
        };
    }

    private static String randomText(Random random) {
        int shape = random.nextInt(20);
        if (shape == 0) {
            return null;
        }
        if (shape == 1) {
            return random.nextBoolean() ? "" : " \t\n ";
        }
        int tokenCount = shape == 2 ? 120 : random.nextInt(8);
        if (tokenCount == 0) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int token = 0; token < tokenCount; token++) {
            if (token > 0) {
                text.append(SEPARATORS[random.nextInt(SEPARATORS.length)]);
            }
            text.append(VOCABULARY[random.nextInt(VOCABULARY.length)]);
        }
        return text.toString();
    }

    /**
     * Verbatim copy of the greedy algorithm before the incremental-similarity
     * rewrite, used as the equivalence oracle.
     */
    private static List<Long> referenceSelect(List<MmrDiversifier.Candidate> candidates,
            double lambda, int maxChunksPerDoc, int limit) {
        final double epsilon = 1e-12;
        if (candidates == null || candidates.isEmpty() || limit <= 0) {
            return List.of();
        }
        double weight = Math.max(0.0, Math.min(1.0, lambda));
        int perDoc = Math.max(1, maxChunksPerDoc);

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (MmrDiversifier.Candidate candidate : candidates) {
            min = Math.min(min, candidate.relevance());
            max = Math.max(max, candidate.relevance());
        }
        double range = max - min;

        List<ReferencePrepared> prepared = new ArrayList<>(candidates.size());
        for (int index = 0; index < candidates.size(); index++) {
            MmrDiversifier.Candidate candidate = candidates.get(index);
            double relevance = range <= epsilon
                    ? 1.0 - (double) index / Math.max(1, candidates.size() - 1)
                    : (candidate.relevance() - min) / range;
            prepared.add(new ReferencePrepared(candidate.chunkId(), candidate.docId(), relevance,
                    referenceTokens(candidate.text()), index, candidate.anchor()));
        }

        boolean[] taken = new boolean[prepared.size()];
        Map<Long, Integer> perDocument = new HashMap<>();
        List<Long> selected = new ArrayList<>();
        while (selected.size() < limit) {
            ReferencePrepared best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (ReferencePrepared candidate : prepared) {
                if (taken[candidate.index()]
                        || (!candidate.anchor()
                                && perDocument.getOrDefault(candidate.docId(), 0) >= perDoc)) {
                    continue;
                }
                double similarity = referenceMaxSimilarity(candidate.tokens(), prepared, taken);
                double score = weight * candidate.relevance() - (1.0 - weight) * similarity;
                if (best == null
                        || score > bestScore + epsilon
                        || (Math.abs(score - bestScore) <= epsilon
                                && candidate.relevance() > best.relevance() + epsilon)) {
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

    private static double referenceMaxSimilarity(Set<String> tokens,
            List<ReferencePrepared> prepared, boolean[] taken) {
        double maximum = 0.0;
        for (ReferencePrepared selected : prepared) {
            if (taken[selected.index()]) {
                maximum = Math.max(maximum, referenceJaccard(tokens, selected.tokens()));
                if (maximum >= 1.0) {
                    return maximum;
                }
            }
        }
        return maximum;
    }

    private static double referenceJaccard(Set<String> first, Set<String> second) {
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

    private static Set<String> referenceTokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(token -> !token.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private record ReferencePrepared(long chunkId, long docId, double relevance,
            Set<String> tokens, int index, boolean anchor) {
    }
}
