package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.domain.SearchHit;

/**
 * Reciprocal-rank fusion across query variants.
 *
 * <p>Each variant contributes {@code weight / (k + rank)} for every chunk it
 * returned. A chunk found by several variants therefore accumulates evidence
 * without any variant's raw score being comparable to another's. The original
 * query is always the first variant and its best hit is anchored: expanding a
 * query must add evidence, not bury the evidence the caller asked for.</p>
 *
 * <p>Duplicates are merged by chunk id; the representative hit keeps the
 * snippet of the variant that ranked it first, so citation and text stay
 * stable. Provenance records every variant and rank that found the chunk.</p>
 */
public final class MultiQueryFusion {

    /** Weight the original query contributes by default. */
    public static final double ORIGINAL_WEIGHT = 1.0;

    /**
     * @param id     variant id ({@code original}, {@code identifier}, ...)
     * @param hits   ranked hits of that variant, best first
     * @param weight contribution factor; 0 excludes the variant
     */
    public record VariantResult(String id, List<SearchHit> hits, double weight) {
        public VariantResult {
            hits = hits == null ? List.of() : List.copyOf(hits);
        }
    }

    /**
     * @param hits              fused and capped result page
     * @param totalMatches      chunks that survive the per-document cap
     * @param uniqueCandidates  distinct chunks across every variant
     * @param duplicatesRemoved {@code sum(hits) - uniqueCandidates}
     * @param variants          variant ids that actually contributed at least
     *                          one hit, in execution order
     * @param anchorInserted    true when the original top hit had to be restored
     */
    public record Merged(List<SearchHit> hits, long totalMatches, int uniqueCandidates,
            int duplicatesRemoved, List<String> variants, boolean anchorInserted) {
    }

    private MultiQueryFusion() {
    }

    /**
     * Contribution weight per variant. The original query is the reference
     * (1.0); an identifier-only list gets a slight edge because an exact code
     * match is stronger evidence than prose overlap; product-scoped lists and
     * the stopword-stripped list are supporting evidence only.
     */
    public static double weightFor(String variantId) {
        if (variantId == null) {
            return 0.5;
        }
        if (MultiQueryPlanner.ORIGINAL.equals(variantId)) {
            return ORIGINAL_WEIGHT;
        }
        if (MultiQueryPlanner.IDENTIFIER.equals(variantId)) {
            // Supporting evidence only: at 1.2 the identifier list's top hit
            // outranked the original top hit and cost IBM MRR. An exact code
            // match is valuable, but it must not replace the prose answer.
            return 0.8;
        }
        if (variantId.startsWith("product:")) {
            return 0.8;
        }
        return 0.5;
    }

    public static Merged fuse(List<VariantResult> results, int rrfK, int limit,
            int maxChunksPerDoc) {
        int k = Math.max(1, rrfK);
        int pageLimit = Math.max(1, limit);
        int cap = Math.max(1, maxChunksPerDoc);
        Map<Long, Accumulator> byChunk = new LinkedHashMap<>();
        Map<String, Integer> hitsPerVariant = new LinkedHashMap<>();
        int totalHits = 0;
        for (VariantResult result : results) {
            if (result.weight() <= 0.0) {
                continue;
            }
            int rank = 0;
            int counted = 0;
            for (SearchHit hit : result.hits()) {
                rank++;
                totalHits++;
                counted++;
                Accumulator accumulator = byChunk.computeIfAbsent(hit.chunkId(),
                        ignored -> new Accumulator(hit));
                if (accumulator.representative == null) {
                    accumulator.representative = hit;
                }
                accumulator.add(result.id(), rank, result.weight() / (k + rank));
                if (MultiQueryPlanner.ORIGINAL.equals(result.id())
                        && accumulator.originalRank == null) {
                    accumulator.originalRank = rank;
                }
            }
            if (counted > 0) {
                hitsPerVariant.put(result.id(), counted);
            }
        }
        List<Accumulator> ordered = new ArrayList<>(byChunk.values());
        ordered.sort((left, right) -> {
            int byScore = Double.compare(right.score, left.score);
            if (byScore != 0) {
                return byScore;
            }
            // A chunk the original query found wins a tie over a variant-only
            // chunk; otherwise the stable chunk id keeps the order repeatable.
            int byOriginal = Integer.compare(
                    left.originalRank == null ? Integer.MAX_VALUE : left.originalRank,
                    right.originalRank == null ? Integer.MAX_VALUE : right.originalRank);
            return byOriginal != 0 ? byOriginal
                    : Long.compare(left.representative.chunkId(), right.representative.chunkId());
        });
        List<SearchHit> selected = new ArrayList<>(pageLimit);
        Map<Long, Integer> perDocument = new HashMap<>();
        int reachable = 0;
        for (Accumulator accumulator : ordered) {
            long docId = accumulator.representative.docId();
            int used = perDocument.getOrDefault(docId, 0);
            if (used >= cap) {
                continue;
            }
            perDocument.put(docId, used + 1);
            reachable++;
            if (selected.size() < pageLimit) {
                selected.add(accumulator.toHit());
            }
        }
        boolean anchorInserted = anchorOriginal(results, selected, pageLimit, cap);
        int unique = byChunk.size();
        return new Merged(List.copyOf(selected), reachable, unique, totalHits - unique,
                List.copyOf(hitsPerVariant.keySet()), anchorInserted);
    }

    /**
     * Guarantees the original query's best chunk is visible in the fused head.
     * It is inserted at position 3 (or earlier when the page is shorter) rather
     * than forced to rank 1: several variants agreeing is real evidence, but
     * three variant-only chunks must not hide the hit the caller's own query
     * returned first.
     */
    private static boolean anchorOriginal(List<VariantResult> results, List<SearchHit> selected,
            int pageLimit, int maxChunksPerDoc) {
        if (pageLimit < 1) {
            return false;
        }
        SearchHit originalTop = null;
        for (VariantResult result : results) {
            if (MultiQueryPlanner.ORIGINAL.equals(result.id()) && !result.hits().isEmpty()) {
                originalTop = result.hits().get(0);
                break;
            }
        }
        if (originalTop == null) {
            return false;
        }
        long chunkId = originalTop.chunkId();
        for (int index = 0; index < selected.size(); index++) {
            if (selected.get(index).chunkId() == chunkId && index < 3) {
                return false;
            }
            if (selected.get(index).chunkId() == chunkId) {
                SearchHit hit = selected.remove(index);
                selected.add(Math.min(2, selected.size()), hit);
                return true;
            }
        }
        // If the document already uses its chunk cap in the head, anchoring
        // the original top would silently break the cap (and disagree with
        // totalMatches). Leave the supported head intact instead.
        long originalDocId = originalTop.docId();
        long sameDocument = selected.stream()
                .filter(hit -> hit.docId() == originalDocId)
                .count();
        if (sameDocument >= maxChunksPerDoc) {
            return false;
        }
        selected.add(Math.min(2, selected.size()), originalTop);
        if (selected.size() > pageLimit) {
            selected.remove(selected.size() - 1);
        }
        return true;
    }

    /** Mutable per-chunk accumulator; only the fusion worker touches it. */
    private static final class Accumulator {
        private SearchHit representative;
        private Integer originalRank;
        private double score;
        private final Map<String, Integer> ranks = new LinkedHashMap<>();

        private Accumulator(SearchHit first) {
            this.representative = first;
        }

        private void add(String variant, int rank, double contribution) {
            score += contribution;
            ranks.putIfAbsent(variant, rank);
        }

        private SearchHit toHit() {
            List<String> ids = new ArrayList<>(ranks.keySet());
            Set<String> distinct = new HashSet<>(ids);
            return representative.withFusion(score,
                    new SearchHit.VariantProvenance(List.copyOf(new LinkedHashSet<>(ids)),
                            Map.copyOf(ranks), distinct.size() > 1));
        }
    }
}
