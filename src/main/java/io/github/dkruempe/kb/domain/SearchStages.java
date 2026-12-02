package io.github.dkruempe.kb.domain;

import java.util.List;
import java.util.Map;

/**
 * Diagnostic view of one retrieval pass. Production ranking never reads this;
 * it exists so evaluation and latency/regression tooling can attribute a
 * missing hit to the BM25 branch, the vector branch, the table branch, fusion
 * or MMR. Maps are keyed by chunk id and are empty for modes that do not run
 * the corresponding branch.
 */
public record SearchStages(
        Map<Long, Integer> bm25Ranks,
        Map<Long, Integer> vectorRanks,
        Map<Long, Integer> tableRanks,
        Map<Long, Double> fusedScores,
        Map<Long, Double> preMmrScores,
        List<Long> mmrOrder,
        boolean tableBranchActive,
        boolean tableIntentPrefilter,
        boolean tableIntentFinal,
        boolean tableIntentRarityEvaluated,
        double tableCoverage) {

    public static final SearchStages EMPTY = new SearchStages(
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
            false, false, false, false, -1.0);

    /** Compatibility constructor for callers that predate table coverage. */
    public SearchStages(Map<Long, Integer> bm25Ranks, Map<Long, Integer> vectorRanks,
            Map<Long, Integer> tableRanks, Map<Long, Double> fusedScores,
            Map<Long, Double> preMmrScores, List<Long> mmrOrder, boolean tableBranchActive,
            boolean tableIntentPrefilter, boolean tableIntentFinal,
            boolean tableIntentRarityEvaluated) {
        this(bm25Ranks, vectorRanks, tableRanks, fusedScores, preMmrScores, mmrOrder,
                tableBranchActive, tableIntentPrefilter, tableIntentFinal,
                tableIntentRarityEvaluated, -1.0);
    }

    public SearchStages {
        bm25Ranks = bm25Ranks == null ? Map.of() : Map.copyOf(bm25Ranks);
        vectorRanks = vectorRanks == null ? Map.of() : Map.copyOf(vectorRanks);
        tableRanks = tableRanks == null ? Map.of() : Map.copyOf(tableRanks);
        fusedScores = fusedScores == null ? Map.of() : Map.copyOf(fusedScores);
        preMmrScores = preMmrScores == null ? Map.of() : Map.copyOf(preMmrScores);
        mmrOrder = mmrOrder == null ? List.of() : List.copyOf(mmrOrder);
    }

    public SearchStages withTableIntent(boolean prefilter, boolean lookup,
            boolean rarityEvaluated) {
        if (tableIntentPrefilter == prefilter && tableIntentFinal == lookup
                && tableIntentRarityEvaluated == rarityEvaluated) {
            return this;
        }
        return new SearchStages(bm25Ranks, vectorRanks, tableRanks, fusedScores, preMmrScores,
                mmrOrder, tableBranchActive, prefilter, lookup, rarityEvaluated, tableCoverage);
    }

    public boolean isEmpty() {
        return bm25Ranks.isEmpty() && vectorRanks.isEmpty() && tableRanks.isEmpty()
                && fusedScores.isEmpty() && preMmrScores.isEmpty() && mmrOrder.isEmpty()
                && !tableBranchActive && !tableIntentPrefilter && !tableIntentFinal;
    }
}
